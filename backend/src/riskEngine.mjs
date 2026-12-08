/**
 * Deterministic Solana Long-Tail Rug & Liquidity Risk Engine.
 * Produces an auditable 0-100 risk score with per-factor breakdown
 * directly from CoinGecko / GeckoTerminal on-chain metrics.
 */

export const RISK_TIERS = Object.freeze({
  LOW: 'LOW',
  MEDIUM: 'MEDIUM',
  HIGH: 'HIGH',
  CRITICAL: 'CRITICAL',
});

function toFiniteNumber(value, fallback = null) {
  if (value === null || value === undefined || value === '') return fallback;
  const num = Number(value);
  return Number.isFinite(num) ? num : fallback;
}

export function classifyRiskTier(score) {
  if (score >= 75) return RISK_TIERS.CRITICAL;
  if (score >= 50) return RISK_TIERS.HIGH;
  if (score >= 25) return RISK_TIERS.MEDIUM;
  return RISK_TIERS.LOW;
}

export function scoreLiquidityDepth(reserveUsd) {
  const maxPoints = 25;
  if (reserveUsd === null || reserveUsd <= 0) {
    return { score: 25, maxPoints, valueUsd: reserveUsd ?? 0, signal: 'ZERO_OR_MISSING_LIQUIDITY' };
  }
  if (reserveUsd < 5_000) {
    return { score: 23, maxPoints, valueUsd: reserveUsd, signal: 'EXTREMELY_THIN_POOL' };
  }
  if (reserveUsd < 20_000) {
    return { score: 18, maxPoints, valueUsd: reserveUsd, signal: 'THIN_LIQUIDITY' };
  }
  if (reserveUsd < 50_000) {
    return { score: 12, maxPoints, valueUsd: reserveUsd, signal: 'MODERATE_LONG_TAIL_DEPTH' };
  }
  if (reserveUsd < 150_000) {
    return { score: 6, maxPoints, valueUsd: reserveUsd, signal: 'HEALTHY_MID_DEPTH' };
  }
  return { score: 1, maxPoints, valueUsd: reserveUsd, signal: 'DEEP_LIQUIDITY' };
}

export function scoreLiquidityToFdv(reserveUsd, fdvUsd) {
  const maxPoints = 20;
  if (reserveUsd === null || reserveUsd <= 0) {
    return { score: 20, maxPoints, ratio: 0, signal: 'NO_BACKING_LIQUIDITY' };
  }
  if (fdvUsd === null || fdvUsd <= 0) {
    return { score: 10, maxPoints, ratio: null, signal: 'UNVERIFIED_OR_ZERO_FDV' };
  }
  const ratio = reserveUsd / fdvUsd;
  if (ratio < 0.01) {
    return { score: 20, maxPoints, ratio: round4(ratio), signal: 'SEVERE_HIGH_FDV_THIN_FLOAT_TRAP' };
  }
  if (ratio < 0.03) {
    return { score: 15, maxPoints, ratio: round4(ratio), signal: 'ELEVATED_FDV_IMBALANCE' };
  }
  if (ratio < 0.08) {
    return { score: 9, maxPoints, ratio: round4(ratio), signal: 'MODERATE_FDV_RATIO' };
  }
  if (ratio < 0.20) {
    return { score: 4, maxPoints, ratio: round4(ratio), signal: 'BALANCED_LIQUIDITY_RATIO' };
  }
  return { score: 0, maxPoints, ratio: round4(ratio), signal: 'STRONG_LIQUIDITY_COVERAGE' };
}

export function scoreWashVolumeAnomaly(volume24hUsd, reserveUsd) {
  const maxPoints = 15;
  const vol = Math.max(0, volume24hUsd ?? 0);
  if (reserveUsd === null || reserveUsd <= 0) {
    return { score: 15, maxPoints, churnRatio: null, signal: 'VOLUME_WITHOUT_RESERVES' };
  }
  const churnRatio = vol / reserveUsd;
  if (churnRatio > 40) {
    return { score: 15, maxPoints, churnRatio: round2(churnRatio), signal: 'EXTREME_WASH_CHURN' };
  }
  if (churnRatio > 20) {
    return { score: 11, maxPoints, churnRatio: round2(churnRatio), signal: 'HIGH_CHURN_ROTATION' };
  }
  if (churnRatio > 10) {
    return { score: 6, maxPoints, churnRatio: round2(churnRatio), signal: 'ELEVATED_TURNOVER' };
  }
  if (churnRatio < 0.05) {
    return { score: 4, maxPoints, churnRatio: round2(churnRatio), signal: 'STAGNANT_DEAD_POOL' };
  }
  return { score: 0, maxPoints, churnRatio: round2(churnRatio), signal: 'ORGANIC_TURNOVER' };
}

export function scoreOrderFlowImbalance(transactions = {}, priceChanges = {}) {
  const maxPoints = 15;
  const h1 = transactions?.h1 || {};
  const m5 = transactions?.m5 || {};
  const buys1h = Math.max(0, toFiniteNumber(h1.buys, 0));
  const sells1h = Math.max(0, toFiniteNumber(h1.sells, 0));
  const total1h = buys1h + sells1h;
  const m5Change = toFiniteNumber(priceChanges?.m5, 0);

  if (total1h === 0) {
    return {
      score: 8,
      maxPoints,
      buys1h,
      sells1h,
      sellRatio1h: null,
      m5ChangePct: m5Change,
      signal: 'NO_RECENT_1H_ORDER_FLOW',
    };
  }

  const sellRatio = sells1h / total1h;
  const buyRatio = buys1h / total1h;
  const m5Total = Math.max(0, toFiniteNumber(m5.buys, 0)) + Math.max(0, toFiniteNumber(m5.sells, 0));

  if ((sellRatio >= 0.78 && total1h >= 10) || m5Change <= -15) {
    return {
      score: 15,
      maxPoints,
      buys1h,
      sells1h,
      sellRatio1h: round4(sellRatio),
      m5ChangePct: m5Change,
      signal: 'HEAVY_SELL_PRESSURE_OR_DUMP',
    };
  }
  if (buyRatio >= 0.94 && total1h >= 20) {
    return {
      score: 11,
      maxPoints,
      buys1h,
      sells1h,
      sellRatio1h: round4(sellRatio),
      m5ChangePct: m5Change,
      signal: 'ONE_SIDED_BOT_ACCUMULATION',
    };
  }
  if (sellRatio >= 0.65 && total1h >= 10) {
    return {
      score: 10,
      maxPoints,
      buys1h,
      sells1h,
      sellRatio1h: round4(sellRatio),
      m5ChangePct: m5Change,
      signal: 'SELL_SKEWED_FLOW',
    };
  }
  if (m5Total === 0 && total1h < 5) {
    return {
      score: 6,
      maxPoints,
      buys1h,
      sells1h,
      sellRatio1h: round4(sellRatio),
      m5ChangePct: m5Change,
      signal: 'SPARSE_ORDER_FLOW',
    };
  }
  return {
    score: 2,
    maxPoints,
    buys1h,
    sells1h,
    sellRatio1h: round4(sellRatio),
    m5ChangePct: m5Change,
    signal: 'BALANCED_TWO_SIDED_FLOW',
  };
}

export function scorePoolAge(poolCreatedAt, nowMs = Date.now()) {
  const maxPoints = 15;
  if (!poolCreatedAt) {
    return { score: 10, maxPoints, ageHours: null, signal: 'UNKNOWN_POOL_AGE' };
  }
  const createdMs = Date.parse(poolCreatedAt);
  if (!Number.isFinite(createdMs)) {
    return { score: 10, maxPoints, ageHours: null, signal: 'INVALID_CREATED_TIMESTAMP' };
  }
  const ageHours = Math.max(0, (nowMs - createdMs) / 3_600_000);
  if (ageHours < 2) {
    return { score: 15, maxPoints, ageHours: round2(ageHours), signal: 'ULTRA_FRESH_LAUNCH_UNDER_2H' };
  }
  if (ageHours < 12) {
    return { score: 12, maxPoints, ageHours: round2(ageHours), signal: 'FRESH_LAUNCH_UNDER_12H' };
  }
  if (ageHours < 48) {
    return { score: 8, maxPoints, ageHours: round2(ageHours), signal: 'EARLY_STAGE_UNDER_48H' };
  }
  if (ageHours < 168) {
    return { score: 4, maxPoints, ageHours: round2(ageHours), signal: 'MATURING_UNDER_7D' };
  }
  return { score: 0, maxPoints, ageHours: round2(ageHours), signal: 'ESTABLISHED_POOL_OVER_7D' };
}

export function scoreVolatilityShock(priceChanges = {}) {
  const maxPoints = 10;
  const m5 = Math.abs(toFiniteNumber(priceChanges?.m5, 0));
  const h1 = Math.abs(toFiniteNumber(priceChanges?.h1, 0));
  const h24 = Math.abs(toFiniteNumber(priceChanges?.h24, 0));

  if (m5 >= 25 || h1 >= 50 || h24 >= 85) {
    return { score: 10, maxPoints, m5AbsPct: round2(m5), h1AbsPct: round2(h1), h24AbsPct: round2(h24), signal: 'EXTREME_PRICE_SHOCK' };
  }
  if (m5 >= 10 || h1 >= 25 || h24 >= 45) {
    return { score: 6, maxPoints, m5AbsPct: round2(m5), h1AbsPct: round2(h1), h24AbsPct: round2(h24), signal: 'HIGH_INTRADAY_VOLATILITY' };
  }
  if (m5 >= 4 || h1 >= 10 || h24 >= 20) {
    return { score: 3, maxPoints, m5AbsPct: round2(m5), h1AbsPct: round2(h1), h24AbsPct: round2(h24), signal: 'MODERATE_VOLATILITY' };
  }
  return { score: 1, maxPoints, m5AbsPct: round2(m5), h1AbsPct: round2(h1), h24AbsPct: round2(h24), signal: 'LOW_VOLATILITY' };
}

export function scorePoolRisk(attributes = {}, nowMs = Date.now()) {
  const reserveUsd = toFiniteNumber(attributes.reserve_in_usd, null);
  const fdvUsd = toFiniteNumber(attributes.fdv_usd, toFiniteNumber(attributes.market_cap_usd, null));
  const volume24hUsd = toFiniteNumber(attributes.volume_usd?.h24, 0);
  const priceChanges = attributes.price_change_percentage || {};
  const transactions = attributes.transactions || {};

  const factors = {
    liquidityDepth: scoreLiquidityDepth(reserveUsd),
    liquidityToFdv: scoreLiquidityToFdv(reserveUsd, fdvUsd),
    washVolumeAnomaly: scoreWashVolumeAnomaly(volume24hUsd, reserveUsd),
    orderFlowImbalance: scoreOrderFlowImbalance(transactions, priceChanges),
    poolAgeRisk: scorePoolAge(attributes.pool_created_at, nowMs),
    volatilityShock: scoreVolatilityShock(priceChanges),
  };

  const rawScore = Object.values(factors).reduce((sum, f) => sum + f.score, 0);
  const score = Math.max(0, Math.min(100, Math.round(rawScore)));
  const tier = classifyRiskTier(score);

  const flags = Object.entries(factors)
    .filter(([, f]) => f.score >= Math.ceil(f.maxPoints * 0.6))
    .map(([key, f]) => ({ factor: key, signal: f.signal, points: f.score, maxPoints: f.maxPoints }));

  const presentMetrics = [
    reserveUsd !== null,
    fdvUsd !== null,
    toFiniteNumber(attributes.volume_usd?.h24, null) !== null,
    Boolean(attributes.pool_created_at),
    Boolean(transactions?.h1),
  ].filter(Boolean).length;

  return {
    score,
    tier,
    confidence: round2(presentMetrics / 5),
    flags,
    factors,
  };
}

export function buildIncludedLookup(included = []) {
  const map = new Map();
  for (const item of included) {
    if (item?.id) map.set(item.id, item);
  }
  return map;
}

export function enrichPool(pool, includedMap = new Map(), nowMs = Date.now()) {
  const attr = pool?.attributes || {};
  const rel = pool?.relationships || {};

  const baseTokenId = rel.base_token?.data?.id;
  const quoteTokenId = rel.quote_token?.data?.id;
  const dexId = rel.dex?.data?.id;

  const baseTokenObj = baseTokenId ? includedMap.get(baseTokenId) : null;
  const quoteTokenObj = quoteTokenId ? includedMap.get(quoteTokenId) : null;
  const dexObj = dexId ? includedMap.get(dexId) : null;

  const baseAddress = baseTokenObj?.attributes?.address || stripNetworkPrefix(baseTokenId);
  const quoteAddress = quoteTokenObj?.attributes?.address || stripNetworkPrefix(quoteTokenId);

  const priceChanges = {
    m5: toFiniteNumber(attr.price_change_percentage?.m5, 0),
    m15: toFiniteNumber(attr.price_change_percentage?.m15, 0),
    m30: toFiniteNumber(attr.price_change_percentage?.m30, 0),
    h1: toFiniteNumber(attr.price_change_percentage?.h1, 0),
    h6: toFiniteNumber(attr.price_change_percentage?.h6, 0),
    h24: toFiniteNumber(attr.price_change_percentage?.h24, 0),
  };

  const txH1 = attr.transactions?.h1 || {};
  const txM5 = attr.transactions?.m5 || {};

  const risk = scorePoolRisk(attr, nowMs);

  return {
    poolAddress: attr.address || stripNetworkPrefix(pool?.id),
    name: attr.name || 'Unknown Pool',
    dex: dexObj?.attributes?.name || stripNetworkPrefix(dexId) || 'solana-dex',
    poolCreatedAt: attr.pool_created_at || null,
    baseToken: {
      address: baseAddress,
      symbol: baseTokenObj?.attributes?.symbol || (attr.name ? attr.name.split('/')[0].trim() : 'UNKNOWN'),
      name: baseTokenObj?.attributes?.name || null,
      imageUrl: baseTokenObj?.attributes?.image_url || null,
      coingeckoCoinId: baseTokenObj?.attributes?.coingecko_coin_id || null,
    },
    quoteToken: {
      address: quoteAddress,
      symbol: quoteTokenObj?.attributes?.symbol || (attr.name?.includes('/') ? attr.name.split('/')[1].trim() : 'SOL'),
    },
    metrics: {
      priceUsd: toFiniteNumber(attr.base_token_price_usd, 0),
      reserveUsd: toFiniteNumber(attr.reserve_in_usd, 0),
      fdvUsd: toFiniteNumber(attr.fdv_usd, null),
      marketCapUsd: toFiniteNumber(attr.market_cap_usd, null),
      volume24hUsd: toFiniteNumber(attr.volume_usd?.h24, 0),
      volume1hUsd: toFiniteNumber(attr.volume_usd?.h1, 0),
      priceChangePct: priceChanges,
      sparklineDeltas: [
        priceChanges.h24,
        priceChanges.h6,
        priceChanges.h1,
        priceChanges.m30,
        priceChanges.m15,
        priceChanges.m5,
      ],
      transactions1h: {
        buys: toFiniteNumber(txH1.buys, 0),
        sells: toFiniteNumber(txH1.sells, 0),
        uniqueTraders: toFiniteNumber(txH1.unique_traders, 0),
      },
      transactions5m: {
        buys: toFiniteNumber(txM5.buys, 0),
        sells: toFiniteNumber(txM5.sells, 0),
      },
    },
    risk,
  };
}

function stripNetworkPrefix(id) {
  if (!id || typeof id !== 'string') return null;
  return id.startsWith('solana_') ? id.slice('solana_'.length) : id;
}

function round2(n) {
  return Math.round(n * 100) / 100;
}

function round4(n) {
  return Math.round(n * 10_000) / 10_000;
}
