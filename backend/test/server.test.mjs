import { after, before, describe, it } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { COINGECKO_ATTRIBUTION, resolveCoinGeckoConfig } from '../src/coingecko.mjs';
import { MEMO_PROGRAM_ID, SEEKER_SGT_GROUP_ADDRESS, SEEKER_SKR_MINT_ADDRESS } from '../src/solanaRpc.mjs';
import { createApp } from '../src/server.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const snapshot = JSON.parse(
  fs.readFileSync(path.resolve(__dirname, '../data/fallback-snapshot.json'), 'utf8'),
);

const SAMPLE_WALLET = 'Vote111111111111111111111111111111111111111';
const SAMPLE_MINT = snapshot.sampleToken?.data?.attributes?.address || '2V1VcRwbu9qpdfApnZ8iMwX8dTjZJK8eRy55jR5Upump';
const SAMPLE_POOL = snapshot.trending?.data?.[0]?.attributes?.address || '2SsqUyn6b56CVFYPuntD7Yjz9XMZVVjEq6CFySjof46c';

function createMockFetch({ failGecko = false } = {}) {
  return async (url, init = {}) => {
    const urlStr = String(url);

    // Solana JSON-RPC mock
    if (init.method === 'POST' || urlStr.includes('solana.com')) {
      const body = JSON.parse(init.body || '{}');
      if (body.method === 'getLatestBlockhash') {
        return jsonResponse({
          jsonrpc: '2.0',
          id: body.id,
          result: { value: { blockhash: 'EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N', lastValidBlockHeight: 331000123 } },
        });
      }
      if (body.method === 'getBalance') {
        return jsonResponse({ jsonrpc: '2.0', id: body.id, result: { value: 2_500_000_000 } });
      }
      if (body.method === 'getTokenAccountsByOwner') {
        const programId = body.params?.[1]?.programId;
        const isMainnet = urlStr.includes('mainnet');
        if (programId === 'TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA') {
          return jsonResponse({
            jsonrpc: '2.0',
            id: body.id,
            result: {
              value: isMainnet
                ? [
                    {
                      account: {
                        data: {
                          parsed: {
                            info: {
                              mint: SEEKER_SKR_MINT_ADDRESS,
                              tokenAmount: { uiAmount: 500, decimals: 6 },
                            },
                          },
                        },
                      },
                    },
                  ]
                : [],
            },
          });
        }
        return jsonResponse({
          jsonrpc: '2.0',
          id: body.id,
          result: {
            value: isMainnet
              ? [
                  {
                    account: {
                      data: {
                        parsed: {
                          info: {
                            mint: 'SgtUniqueDeviceMint11111111111111111111111',
                            tokenAmount: { uiAmount: 1, decimals: 0 },
                          },
                        },
                      },
                    },
                  },
                ]
              : [],
          },
        });
      }
      if (body.method === 'getMultipleAccounts') {
        return jsonResponse({
          jsonrpc: '2.0',
          id: body.id,
          result: {
            value: [
              {
                data: {
                  parsed: {
                    info: {
                      extensions: [
                        {
                          extension: 'groupMemberPointer',
                          state: { groupAddress: SEEKER_SGT_GROUP_ADDRESS },
                        },
                      ],
                    },
                  },
                },
              },
            ],
          },
        });
      }
    }

    // CoinGecko / GeckoTerminal mock
    if (failGecko) {
      return new Response(JSON.stringify({ error: 'rate limited' }), { status: 429 });
    }
    if (urlStr.includes('/trending_pools')) {
      return jsonResponse(snapshot.trending);
    }
    if (urlStr.includes('/new_pools')) {
      return jsonResponse(snapshot.newPools);
    }
    if (urlStr.includes(`/tokens/${SAMPLE_MINT}`)) {
      return jsonResponse(snapshot.sampleToken);
    }
    if (urlStr.includes(`/pools/${SAMPLE_POOL}/ohlcv`)) {
      return jsonResponse(snapshot.sampleOhlcv);
    }
    if (urlStr.includes(`/pools/${SAMPLE_POOL}`)) {
      return jsonResponse({
        data: snapshot.trending.data[0],
        included: snapshot.trending.included,
      });
    }

    return new Response(JSON.stringify({ error: 'not found' }), { status: 404 });
  };
}

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('CoinGecko Config Resolution', () => {
  it('selects public-geckoterminal with zero key, demo with standard key, and pro with pro tier', () => {
    assert.equal(resolveCoinGeckoConfig({}).mode, 'public-geckoterminal');

    const demo = resolveCoinGeckoConfig({ COINGECKO_API_KEY: 'CG-abc123' });
    assert.equal(demo.mode, 'demo');
    assert.equal(demo.headers['x-cg-demo-api-key'], 'CG-abc123');

    const pro = resolveCoinGeckoConfig({ COINGECKO_API_KEY: 'CG-xyz999', COINGECKO_TIER: 'pro' });
    assert.equal(pro.mode, 'pro');
    assert.equal(pro.headers['x-cg-pro-api-key'], 'CG-xyz999');
  });
});

describe('HTTP Server Integration Tests (All 7 Endpoints)', () => {
  let server;
  let baseUrl;

  before(async () => {
    const app = createApp({ fetchFn: createMockFetch(), snapshotData: snapshot });
    server = app.server;
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    const addr = server.address();
    baseUrl = `http://127.0.0.1:${addr.port}`;
  });

  after(async () => {
    await new Promise((resolve) => server.close(resolve));
  });

  it('GET /health returns 200, CORS headers, cache stats, and CoinGecko attribution', async () => {
    const res = await fetch(`${baseUrl}/health`);
    assert.equal(res.status, 200);
    assert.equal(res.headers.get('access-control-allow-origin'), '*');
    const body = await res.json();
    assert.equal(body.status, 'ok');
    assert.equal(body.coingeckoMode, 'public-geckoterminal');
    assert.equal(body.attribution, COINGECKO_ATTRIBUTION);
  });

  it('GET /api/solana/trending returns enriched pools and hits TTL cache on 2nd call', async () => {
    const res1 = await fetch(`${baseUrl}/api/solana/trending?limit=5`);
    assert.equal(res1.status, 200);
    const body1 = await res1.json();
    assert.equal(body1.attribution, COINGECKO_ATTRIBUTION);
    assert.equal(body1.pools.length, 5);
    assert.equal(body1.cacheStatus, 'MISS_LIVE');
    assert.ok(typeof body1.pools[0].risk.score === 'number');

    const res2 = await fetch(`${baseUrl}/api/solana/trending?limit=5`);
    const body2 = await res2.json();
    assert.equal(body2.cacheStatus, 'HIT');
    assert.equal(res2.headers.get('x-cache-status'), 'HIT');
  });

  it('GET /api/solana/new-pools returns pools ranked by risk score descending', async () => {
    const res = await fetch(`${baseUrl}/api/solana/new-pools?limit=8`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.attribution, COINGECKO_ATTRIBUTION);
    assert.equal(body.pools.length, 8);
    for (let i = 1; i < body.pools.length; i++) {
      assert.ok(body.pools[i - 1].risk.score >= body.pools[i].risk.score);
    }
  });

  it('GET /api/solana/token/:address/risk supports mint address, pool address, and rejects invalid address with 400', async () => {
    const badRes = await fetch(`${baseUrl}/api/solana/token/not-valid!/risk`);
    assert.equal(badRes.status, 400);

    const mintRes = await fetch(`${baseUrl}/api/solana/token/${SAMPLE_MINT}/risk`);
    assert.equal(mintRes.status, 200);
    const mintBody = await mintRes.json();
    assert.equal(mintBody.attribution, COINGECKO_ATTRIBUTION);
    assert.ok(mintBody.pool?.risk?.factors);
    assert.ok(Array.isArray(mintBody.ohlcv24h) && mintBody.ohlcv24h.length > 0);

    const poolRes = await fetch(`${baseUrl}/api/solana/token/${SAMPLE_POOL}/risk`);
    assert.equal(poolRes.status, 200);
    const poolBody = await poolRes.json();
    assert.equal(poolBody.pool.poolAddress, SAMPLE_POOL);
  });

  it('GET /api/solana/wallet/:pubkey/seeker-status checks Devnet balance + Mainnet SGT/SKR and supports judgeDemo', async () => {
    const badRes = await fetch(`${baseUrl}/api/solana/wallet/123/seeker-status`);
    assert.equal(badRes.status, 400);

    const res = await fetch(`${baseUrl}/api/solana/wallet/${SAMPLE_WALLET}/seeker-status?cluster=devnet`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.cluster, 'devnet');
    assert.equal(body.solBalance, 2.5);
    assert.equal(body.seeker.hasSgt, true);
    assert.equal(body.seeker.hasSkr, true);
    assert.equal(body.seeker.skrBalance, 500);
    assert.equal(body.seeker.verifiedCluster, 'mainnet-beta');

    const demoRes = await fetch(`${baseUrl}/api/solana/wallet/${SAMPLE_WALLET}/seeker-status?cluster=devnet&judgeDemo=true`);
    const demoBody = await demoRes.json();
    assert.equal(demoBody.seeker.isJudgeDemoOverride, true);
  });

  it('GET /api/solana/latest-blockhash returns Devnet blockhash and Memo program ID', async () => {
    const res = await fetch(`${baseUrl}/api/solana/latest-blockhash?cluster=devnet`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.cluster, 'devnet');
    assert.equal(body.memoProgramId, MEMO_PROGRAM_ID);
    assert.ok(typeof body.blockhash === 'string' && body.blockhash.length > 20);
  });

  it('GET /api/judge-trace returns cache hit rate, recent requests, RPC health, and sample risk trace', async () => {
    const res = await fetch(`${baseUrl}/api/judge-trace`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.attribution, COINGECKO_ATTRIBUTION);
    assert.ok(body.cache.hitRate > 0);
    assert.ok(Array.isArray(body.recentRequests) && body.recentRequests.length > 0);
    assert.ok(body.sampleRiskTrace?.factors);
    assert.ok(body.solanaRpc?.devnetProbe?.blockhash);
  });

  it('handles OPTIONS preflight and returns 404 for unknown routes', async () => {
    const optRes = await fetch(`${baseUrl}/health`, { method: 'OPTIONS' });
    assert.equal(optRes.status, 204);

    const notFound = await fetch(`${baseUrl}/api/nonexistent`);
    assert.equal(notFound.status, 404);
  });
});

describe('Resilient Snapshot Fallback on Upstream 429', () => {
  let server;
  let baseUrl;

  before(async () => {
    const app = createApp({ fetchFn: createMockFetch({ failGecko: true }), snapshotData: snapshot });
    server = app.server;
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    baseUrl = `http://127.0.0.1:${server.address().port}`;
  });

  after(async () => {
    await new Promise((resolve) => server.close(resolve));
  });

  it('NEVER returns HTTP 500 when CoinGecko/GeckoTerminal returns 429 rate-limit', async () => {
    const [trRes, nwRes, tokRes] = await Promise.all([
      fetch(`${baseUrl}/api/solana/trending?limit=3`),
      fetch(`${baseUrl}/api/solana/new-pools?limit=3`),
      fetch(`${baseUrl}/api/solana/token/${SAMPLE_MINT}/risk`),
    ]);

    assert.equal(trRes.status, 200);
    assert.equal(nwRes.status, 200);
    assert.equal(tokRes.status, 200);

    const trBody = await trRes.json();
    const nwBody = await nwRes.json();
    const tokBody = await tokRes.json();

    assert.equal(trBody.cacheStatus, 'SNAPSHOT_FALLBACK');
    assert.equal(nwBody.cacheStatus, 'SNAPSHOT_FALLBACK');
    assert.equal(tokBody.cacheStatus, 'SNAPSHOT_FALLBACK');
    assert.equal(trBody.pools.length, 3);
    assert.equal(trBody.attribution, COINGECKO_ATTRIBUTION);
  });
});
