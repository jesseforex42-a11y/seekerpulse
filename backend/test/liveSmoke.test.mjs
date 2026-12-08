import { after, before, describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { COINGECKO_ATTRIBUTION } from '../src/coingecko.mjs';
import { MEMO_PROGRAM_ID } from '../src/solanaRpc.mjs';
import { createApp } from '../src/server.mjs';

describe('Live Upstream Smoke Tests (GeckoTerminal + Solana Devnet RPC)', () => {
  let server;
  let baseUrl;

  before(async () => {
    const app = createApp();
    server = app.server;
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    baseUrl = `http://127.0.0.1:${server.address().port}`;
  });

  after(async () => {
    await new Promise((resolve) => server.close(resolve));
  });

  it('fetches live trending Solana pools from GeckoTerminal and computes risk scores', async () => {
    const t0 = performance.now();
    const res = await fetch(`${baseUrl}/api/solana/trending?limit=5`);
    const elapsedMs = Math.round(performance.now() - t0);
    assert.equal(res.status, 200);

    const body = await res.json();
    assert.equal(body.attribution, COINGECKO_ATTRIBUTION);
    assert.ok(body.pools.length >= 1);
    const first = body.pools[0];
    assert.ok(typeof first.risk.score === 'number');
    assert.ok(['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].includes(first.risk.tier));

    console.log(
      `[LIVE SMOKE] trending status=${body.cacheStatus} totalMs=${elapsedMs} upstreamMs=${body.upstreamLatencyMs} sample=${first.name} (${first.poolAddress}) risk=${first.risk.score}/${first.risk.tier}`,
    );
  });

  it('fetches live latest blockhash from Solana Devnet RPC', async () => {
    const t0 = performance.now();
    const res = await fetch(`${baseUrl}/api/solana/latest-blockhash?cluster=devnet`);
    const elapsedMs = Math.round(performance.now() - t0);
    assert.equal(res.status, 200);

    const body = await res.json();
    assert.equal(body.cluster, 'devnet');
    assert.equal(body.memoProgramId, MEMO_PROGRAM_ID);
    assert.ok(typeof body.blockhash === 'string' && body.blockhash.length >= 32);

    console.log(
      `[LIVE SMOKE] devnet blockhash=${body.blockhash} lastValidBlockHeight=${body.lastValidBlockHeight} totalMs=${elapsedMs} rpcMs=${body.latencyMs}`,
    );
  });

  it('fetches live deep token risk + 24h OHLCV + judge-trace', async () => {
    const trendingRes = await fetch(`${baseUrl}/api/solana/trending?limit=1`);
    const trending = await trendingRes.json();
    const sampleAddress = trending.pools[0].baseToken.address;

    const riskRes = await fetch(`${baseUrl}/api/solana/token/${sampleAddress}/risk`);
    assert.equal(riskRes.status, 200);
    const riskBody = await riskRes.json();
    assert.equal(riskBody.attribution, COINGECKO_ATTRIBUTION);
    assert.ok(riskBody.pool?.risk?.factors);

    const traceRes = await fetch(`${baseUrl}/api/judge-trace`);
    assert.equal(traceRes.status, 200);
    const traceBody = await traceRes.json();
    assert.ok(traceBody.solanaRpc?.devnetProbe?.blockhash);
    assert.ok(traceBody.sampleRiskTrace?.factors);

    console.log(
      `[LIVE SMOKE] token=${sampleAddress} ohlcvCandles=${riskBody.ohlcv24h.length} judgeTraceCacheHitRate=${traceBody.cache.hitRate}`,
    );
  });
});
