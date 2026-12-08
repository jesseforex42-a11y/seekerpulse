import http from 'node:http';
import { pathToFileURL } from 'node:url';
import { COINGECKO_ATTRIBUTION, createCoinGeckoClient } from './coingecko.mjs';
import { scorePoolRisk } from './riskEngine.mjs';
import { createSolanaRpcClient, isValidSolanaAddress } from './solanaRpc.mjs';

const STARTED_AT = Date.now();
const MAX_TRACE_ENTRIES = 25;

export function createApp(options = {}) {
  const cgClient = options.cgClient || createCoinGeckoClient(options);
  const solanaClient = options.solanaClient || createSolanaRpcClient(options);
  const recentTraces = [];

  function pushTrace(entry) {
    recentTraces.unshift(entry);
    if (recentTraces.length > MAX_TRACE_ENTRIES) {
      recentTraces.length = MAX_TRACE_ENTRIES;
    }
  }

  function sendJson(res, statusCode, payload, meta = {}) {
    const body = JSON.stringify(payload, null, 2);
    res.writeHead(statusCode, {
      'Content-Type': 'application/json; charset=utf-8',
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Methods': 'GET, OPTIONS',
      'Access-Control-Allow-Headers': 'Content-Type, Accept',
      'X-Powered-By': 'SeekerPulse-Node22',
      ...(meta.cacheStatus ? { 'X-Cache-Status': meta.cacheStatus } : {}),
    });
    res.end(body);
  }

  async function handleRequest(req, res) {
    const reqStart = performance.now();
    const method = req.method || 'GET';

    if (method === 'OPTIONS') {
      res.writeHead(204, {
        'Access-Control-Allow-Origin': '*',
        'Access-Control-Allow-Methods': 'GET, OPTIONS',
        'Access-Control-Allow-Headers': 'Content-Type, Accept',
      });
      res.end();
      return;
    }

    if (method !== 'GET') {
      sendJson(res, 405, { error: 'Method Not Allowed', allowed: ['GET', 'OPTIONS'] });
      return;
    }

    const url = new URL(req.url || '/', 'http://localhost');
    const pathname = url.pathname;
    let statusCode = 200;
    let cacheStatus = null;

    try {
      // 1. GET /health
      if (pathname === '/health') {
        const stats = cgClient.getStats();
        const payload = {
          status: 'ok',
          service: 'seekerpulse-backend',
          uptimeSeconds: Math.round((Date.now() - STARTED_AT) / 1000),
          coingeckoMode: stats.mode,
          attribution: COINGECKO_ATTRIBUTION,
          cache: {
            entries: stats.cacheEntries,
            hits: stats.cacheHits,
            misses: stats.cacheMisses,
            hitRate: stats.cacheHitRate,
            staleFallbacks: stats.staleFallbacks,
            snapshotFallbacks: stats.snapshotFallbacks,
          },
        };
        sendJson(res, 200, payload);
        return;
      }

      // 2. GET /api/judge-trace
      if (pathname === '/api/judge-trace') {
        const cgStats = cgClient.getStats();
        const rpcHealth = solanaClient.getHealth();
        let sampleRiskTrace = null;
        try {
          const trendingSample = await cgClient.getTrendingPools(1);
          const firstPool = trendingSample.pools?.[0] || null;
          sampleRiskTrace = firstPool
            ? {
                poolAddress: firstPool.poolAddress,
                name: firstPool.name,
                cacheStatus: trendingSample.cacheStatus,
                upstreamLatencyMs: trendingSample.upstreamLatencyMs,
                riskScore: firstPool.risk.score,
                riskTier: firstPool.risk.tier,
                factors: firstPool.risk.factors,
              }
            : null;
          cacheStatus = trendingSample.cacheStatus;
        } catch {
          sampleRiskTrace = {
            syntheticSample: true,
            ...scorePoolRisk({
              reserve_in_usd: '12500',
              fdv_usd: '2500000',
              volume_usd: { h24: '650000' },
              price_change_percentage: { m5: '-18.2', h1: '-24.5', h24: '-41.0' },
              transactions: { h1: { buys: 14, sells: 68 } },
              pool_created_at: new Date(Date.now() - 90 * 60_000).toISOString(),
            }),
          };
        }

        let liveDevnetProbe = null;
        if (url.searchParams.get('probeRpc') !== 'false') {
          try {
            liveDevnetProbe = await solanaClient.getLatestBlockhash('devnet');
          } catch (err) {
            liveDevnetProbe = { error: err instanceof Error ? err.message : String(err) };
          }
        }

        const payload = {
          service: 'seekerpulse-backend',
          attribution: COINGECKO_ATTRIBUTION,
          generatedAt: new Date().toISOString(),
          uptimeSeconds: Math.round((Date.now() - STARTED_AT) / 1000),
          upstream: {
            coingeckoMode: cgStats.mode,
            lastLatencyMs: cgStats.lastLatencyMs,
            avgLatencyMs: cgStats.avgLatencyMs,
            upstreamSuccess: cgStats.upstreamSuccess,
            upstreamErrors: cgStats.upstreamErrors,
            lastError: cgStats.lastError,
          },
          cache: {
            entries: cgStats.cacheEntries,
            requests: cgStats.requests,
            hits: cgStats.cacheHits,
            misses: cgStats.cacheMisses,
            hitRate: cgStats.cacheHitRate,
            staleFallbacks: cgStats.staleFallbacks,
            snapshotFallbacks: cgStats.snapshotFallbacks,
          },
          solanaRpc: {
            health: solanaClient.getHealth(),
            devnetProbe: liveDevnetProbe,
          },
          sampleRiskTrace,
          recentRequests: recentTraces,
        };
        sendJson(res, 200, payload, { cacheStatus });
        return;
      }

      // 3. GET /api/solana/trending?limit=20
      if (pathname === '/api/solana/trending') {
        const limit = url.searchParams.get('limit') || '20';
        const data = await cgClient.getTrendingPools(limit);
        cacheStatus = data.cacheStatus;
        sendJson(res, 200, data, { cacheStatus });
        return;
      }

      // 4. GET /api/solana/new-pools?limit=20
      if (pathname === '/api/solana/new-pools') {
        const limit = url.searchParams.get('limit') || '20';
        const data = await cgClient.getNewPools(limit);
        cacheStatus = data.cacheStatus;
        sendJson(res, 200, data, { cacheStatus });
        return;
      }

      // 5. GET /api/solana/token/:address/risk
      const tokenRiskMatch = pathname.match(/^\/api\/solana\/token\/([^/]+)\/risk$/);
      if (tokenRiskMatch) {
        const address = decodeURIComponent(tokenRiskMatch[1]);
        if (!isValidSolanaAddress(address)) {
          statusCode = 400;
          sendJson(res, 400, {
            error: 'Invalid Solana mint or pool address',
            address,
            attribution: COINGECKO_ATTRIBUTION,
          });
          return;
        }
        const data = await cgClient.getTokenOrPoolRisk(address);
        cacheStatus = data.cacheStatus;
        sendJson(res, 200, data, { cacheStatus });
        return;
      }

      // 6. GET /api/solana/wallet/:pubkey/seeker-status?cluster=devnet
      const walletMatch = pathname.match(/^\/api\/solana\/wallet\/([^/]+)\/seeker-status$/);
      if (walletMatch) {
        const pubkey = decodeURIComponent(walletMatch[1]);
        if (!isValidSolanaAddress(pubkey)) {
          statusCode = 400;
          sendJson(res, 400, {
            error: 'Invalid Solana wallet public key',
            pubkey,
          });
          return;
        }
        const cluster = url.searchParams.get('cluster') || 'devnet';
        const judgeDemo = url.searchParams.get('judgeDemo') === 'true' || url.searchParams.get('judgeDemo') === '1';
        const checkMainnetSeeker = url.searchParams.get('checkMainnetSeeker') !== 'false';
        const status = await solanaClient.getWalletSeekerStatus(pubkey, {
          cluster,
          judgeDemo,
          checkMainnetSeeker,
        });
        sendJson(res, 200, status);
        return;
      }

      // 7. GET /api/solana/latest-blockhash?cluster=devnet
      if (pathname === '/api/solana/latest-blockhash') {
        const cluster = url.searchParams.get('cluster') || 'devnet';
        const bh = await solanaClient.getLatestBlockhash(cluster);
        sendJson(res, 200, bh);
        return;
      }

      statusCode = 404;
      sendJson(res, 404, { error: 'Not Found', path: pathname });
    } catch (err) {
      statusCode = 502;
      sendJson(res, 502, {
        error: 'Upstream RPC Error',
        message: err instanceof Error ? err.message : String(err),
      });
    } finally {
      const durationMs = Math.round((performance.now() - reqStart) * 100) / 100;
      if (pathname !== '/api/judge-trace') {
        pushTrace({
          timestamp: new Date().toISOString(),
          method,
          path: pathname + url.search,
          statusCode,
          cacheStatus,
          durationMs,
        });
      }
    }
  }

  const server = http.createServer((req, res) => {
    handleRequest(req, res);
  });

  return { server, handleRequest, cgClient, solanaClient };
}

const isMainModule =
  process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;

if (isMainModule) {
  const port = Number(process.env.PORT || 8080);
  const host = process.env.HOST || '0.0.0.0';
  const { server, cgClient } = createApp();
  server.listen(port, host, () => {
    console.log(
      JSON.stringify({
        event: 'server_started',
        port,
        host,
        coingeckoMode: cgClient.config.mode,
      }),
    );
  });
}
