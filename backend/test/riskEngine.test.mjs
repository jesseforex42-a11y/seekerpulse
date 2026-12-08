import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  RISK_TIERS,
  buildIncludedLookup,
  classifyRiskTier,
  enrichPool,
  scoreLiquidityDepth,
  scoreLiquidityToFdv,
  scoreOrderFlowImbalance,
  scorePoolAge,
  scorePoolRisk,
  scoreVolatilityShock,
  scoreWashVolumeAnomaly,
} from '../src/riskEngine.mjs';

const FIXED_NOW = Date.parse('2026-12-08T12:00:00Z');

describe('Risk Engine - Factor Unit Tests', () => {
  it('scores zero and missing liquidity as maximum depth risk', () => {
    assert.equal(scoreLiquidityDepth(0).score, 25);
    assert.equal(scoreLiquidityDepth(null).score, 25);
    assert.equal(scoreLiquidityDepth(-500).score, 25);
    assert.equal(scoreLiquidityDepth(250_000).score, 1);
  });

  it('flags high-FDV thin-float traps and handles fdv=0 gracefully', () => {
    const trap = scoreLiquidityToFdv(10_000, 5_000_000);
    assert.equal(trap.score, 20);
    assert.equal(trap.signal, 'SEVERE_HIGH_FDV_THIN_FLOAT_TRAP');

    const zeroFdv = scoreLiquidityToFdv(25_000, 0);
    assert.equal(zeroFdv.score, 10);
    assert.equal(zeroFdv.ratio, null);

    const healthy = scoreLiquidityToFdv(100_000, 400_000);
    assert.equal(healthy.score, 0);
  });

  it('detects extreme wash volume churn vs stagnant pools', () => {
    const wash = scoreWashVolumeAnomaly(1_000_000, 15_000);
    assert.equal(wash.score, 15);
    assert.equal(wash.signal, 'EXTREME_WASH_CHURN');

    const stagnant = scoreWashVolumeAnomaly(100, 50_000);
    assert.equal(stagnant.score, 4);
    assert.equal(stagnant.signal, 'STAGNANT_DEAD_POOL');

    const organic = scoreWashVolumeAnomaly(100_000, 50_000);
    assert.equal(organic.score, 0);
  });

  it('detects heavy sell-off dumps and one-sided bot pumps in order flow', () => {
    const dump = scoreOrderFlowImbalance(
      { h1: { buys: 5, sells: 45 }, m5: { buys: 1, sells: 10 } },
      { m5: -18.5 },
    );
    assert.equal(dump.score, 15);
    assert.equal(dump.signal, 'HEAVY_SELL_PRESSURE_OR_DUMP');

    const botPump = scoreOrderFlowImbalance(
      { h1: { buys: 98, sells: 2 }, m5: { buys: 20, sells: 0 } },
      { m5: 6.2 },
    );
    assert.equal(botPump.score, 11);
    assert.equal(botPump.signal, 'ONE_SIDED_BOT_ACCUMULATION');

    const noFlow = scoreOrderFlowImbalance({}, {});
    assert.equal(noFlow.score, 8);
  });

  it('scores ultra-fresh pools (<2h) vs established pools (>7d) and invalid timestamps', () => {
    const fresh = scorePoolAge(new Date(FIXED_NOW - 45 * 60_000).toISOString(), FIXED_NOW);
    assert.equal(fresh.score, 15);
    assert.equal(fresh.signal, 'ULTRA_FRESH_LAUNCH_UNDER_2H');

    const old = scorePoolAge(new Date(FIXED_NOW - 14 * 24 * 3_600_000).toISOString(), FIXED_NOW);
    assert.equal(old.score, 0);

    const invalid = scorePoolAge('not-a-date', FIXED_NOW);
    assert.equal(invalid.score, 10);
  });

  it('scores extreme volatility shock across m5, h1, h24', () => {
    const shock = scoreVolatilityShock({ m5: '-28.4', h1: '12.0', h24: '40.0' });
    assert.equal(shock.score, 10);
    assert.equal(shock.signal, 'EXTREME_PRICE_SHOCK');

    const calm = scoreVolatilityShock({ m5: '0.4', h1: '-1.2', h24: '3.1' });
    assert.equal(calm.score, 1);
  });

  it('produces LOW risk for established deep pool and CRITICAL risk for toxic fresh launch', () => {
    const safePool = scorePoolRisk(
      {
        reserve_in_usd: '450000',
        fdv_usd: '1200000',
        volume_usd: { h24: '320000' },
        price_change_percentage: { m5: '0.5', h1: '1.8', h24: '5.4' },
        transactions: { h1: { buys: 64, sells: 58 }, m5: { buys: 6, sells: 5 } },
        pool_created_at: new Date(FIXED_NOW - 30 * 24 * 3_600_000).toISOString(),
      },
      FIXED_NOW,
    );
    assert.equal(safePool.tier, RISK_TIERS.LOW);
    assert.ok(safePool.score < 25, `Expected LOW < 25, got ${safePool.score}`);
    assert.equal(safePool.confidence, 1);

    const toxicPool = scorePoolRisk(
      {
        reserve_in_usd: '2200',
        fdv_usd: '9000000',
        volume_usd: { h24: '350000' },
        price_change_percentage: { m5: '-31.0', h1: '-62.0', h24: '-89.0' },
        transactions: { h1: { buys: 8, sells: 92 }, m5: { buys: 1, sells: 19 } },
        pool_created_at: new Date(FIXED_NOW - 20 * 60_000).toISOString(),
      },
      FIXED_NOW,
    );
    assert.equal(toxicPool.tier, RISK_TIERS.CRITICAL);
    assert.ok(toxicPool.score >= 85, `Expected CRITICAL >= 85, got ${toxicPool.score}`);
    assert.ok(toxicPool.flags.length >= 5);
  });

  it('handles completely empty/missing pool fields without NaN or throwing', () => {
    const emptyRisk = scorePoolRisk({}, FIXED_NOW);
    assert.equal(Number.isInteger(emptyRisk.score), true);
    assert.ok(emptyRisk.score >= 0 && emptyRisk.score <= 100);
    assert.equal(classifyRiskTier(emptyRisk.score), emptyRisk.tier);
    assert.equal(emptyRisk.confidence, 0);
  });

  it('enriches raw GeckoTerminal pool with included token & dex metadata', () => {
    const rawPool = {
      id: 'solana_PoolAddr111',
      attributes: {
        address: 'PoolAddr111',
        name: 'SEEK / SOL',
        base_token_price_usd: '0.0125',
        reserve_in_usd: '85000',
        fdv_usd: '420000',
        volume_usd: { h24: '210000', h1: '18000' },
        price_change_percentage: { m5: '1.2', m15: '2.4', m30: '3.0', h1: '5.5', h6: '9.1', h24: '14.2' },
        transactions: { h1: { buys: 42, sells: 33, unique_traders: 51 }, m5: { buys: 4, sells: 3 } },
        pool_created_at: new Date(FIXED_NOW - 72 * 3_600_000).toISOString(),
      },
      relationships: {
        base_token: { data: { id: 'solana_MintBase111', type: 'token' } },
        quote_token: { data: { id: 'solana_So11111111111111111111111111111111111111112', type: 'token' } },
        dex: { data: { id: 'raydium', type: 'dex' } },
      },
    };
    const included = buildIncludedLookup([
      { id: 'solana_MintBase111', type: 'token', attributes: { address: 'MintBase111', symbol: 'SEEK', name: 'Seeker Test' } },
      { id: 'solana_So11111111111111111111111111111111111111112', type: 'token', attributes: { address: 'So11111111111111111111111111111111111111112', symbol: 'SOL' } },
      { id: 'raydium', type: 'dex', attributes: { name: 'Raydium' } },
    ]);

    const enriched = enrichPool(rawPool, included, FIXED_NOW);
    assert.equal(enriched.poolAddress, 'PoolAddr111');
    assert.equal(enriched.dex, 'Raydium');
    assert.equal(enriched.baseToken.symbol, 'SEEK');
    assert.equal(enriched.quoteToken.symbol, 'SOL');
    assert.equal(enriched.metrics.sparklineDeltas.length, 6);
    assert.ok(['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].includes(enriched.risk.tier));
  });
});
