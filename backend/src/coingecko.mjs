import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildIncludedLookup, enrichPool } from './riskEngine.mjs';

export const COINGECKO_ATTRIBUTION = 'Data powered by CoinGecko API (https://www.coingecko.com)';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const DEFAULT_SNAPSHOT_PATH = path.resolve(__dirname, '../data/fallback-snapshot.json');

export function resolveCoinGeckoConfig(env = process.env) {
  const apiKey = (env.COINGECKO_API_KEY || '').trim();
  const explicitTier = (env.COINGECKO_TIER || 'auto').trim().toLowerCase();

  if (!apiKey) {
    return {
      mode: 'public-geckoterminal',
      baseUrl: 'https://api.geckoterminal.com/api/v2/networks/solana',
      headers: {
        Accept: 'application/json',
        'User-Agent': 'SeekerPulse-Backend/1.0',
      },
    };
  }

  const isPro = explicitTier === 'pro' || (explicitTier === 'auto' && apiKey.toLowerCase().startsWith('cg-pro'));
  if (isPro) {
    return {
      mode: 'pro',
      baseUrl: 'https://pro-api.coingecko.com/api/v3/onchain/networks/solana',
      headers: {
        Accept: 'application/json',
        'x-cg-pro-api-key': apiKey,
        'User-Agent': 'SeekerPulse-Backend/1.0',
      },
    };
  }

  return {
    mode: 'demo',
    baseUrl: 'https://api.coingecko.com/api/v3/onchain/networks/solana',
    headers: {
      Accept: 'application/json',
      'x-cg-demo-api-key': apiKey,
      'User-Agent': 'SeekerPulse-Backend/1.0',
    },
  };
}

function loadSnapshot(snapshotPath = DEFAULT_SNAPSHOT_PATH) {
  try {
    const raw = fs.readFileSync(snapshotPath, 'utf8');
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

export function createCoinGeckoClient(options = {}) {
  const env = options.env || process.env;
  const config = resolveCoinGeckoConfig(env);
  const fetchFn = options.fetchFn || globalThis.fetch;
  const cacheTtlMs = Number(options.cacheTtlMs ?? env.CACHE_TTL_MS ?? 45_000);
  const staleTtlMs = Number(options.staleTtlMs ?? env.STALE_TTL_MS ?? 300_000);
  const timeoutMs = Number(options.timeoutMs ?? 6_500);
  const snapshot = options.snapshotData !== undefined ? options.snapshotData : loadSnapshot(options.snapshotPath);

  const cache = new Map();
  const stats = {
    mode: config.mode,
    requests: 0,
    cacheHits: 0,
    cacheMisses: 0,
    staleFallbacks: 0,
    snapshotFallbacks: 0,
    upstreamSuccess: 0,
    upstreamErrors: 0,
    lastLatencyMs: null,
    avgLatencyMs: null,
    lastError: null,
  };

  function recordLatency(ms) {
    stats.lastLatencyMs = Math.round(ms * 100) / 100;
    if (stats.avgLatencyMs === null) {
      stats.avgLatencyMs = stats.lastLatencyMs;
    } else {
      stats.avgLatencyMs = Math.round((stats.avgLatencyMs * 0.7 + stats.lastLatencyMs * 0.3) * 100) / 100;
    }
  }

  async function fetchJsonWithFallback(cacheKey, urlPath, fallbackPayloadBuilder) {
    stats.requests += 1;
    const now = Date.now();
    const cached = cache.get(cacheKey);

    if (cached && now - cached.fetchedAt <= cacheTtlMs) {
      stats.cacheHits += 1;
      return {
        data: cached.data,
        cacheStatus: 'HIT',
        fetchedAt: new Date(cached.fetchedAt).toISOString(),
        upstreamLatencyMs: 0,
      };
    }

    stats.cacheMisses += 1;
    const url = `${config.baseUrl}${urlPath}`;
    const start = performance.now();

    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), timeoutMs);
      let res;
      try {
        res = await fetchFn(url, { headers: config.headers, signal: controller.signal });
      } finally {
        clearTimeout(timer);
      }

      const elapsed = performance.now() - start;
      recordLatency(elapsed);

      if (!res.ok) {
        throw new Error(`Upstream HTTP ${res.status} for ${urlPath}`);
      }

      const json = await res.json();
      stats.upstreamSuccess += 1;
      cache.set(cacheKey, { data: json, fetchedAt: now });

      return {
        data: json,
        cacheStatus: 'MISS_LIVE',
        fetchedAt: new Date(now).toISOString(),
        upstreamLatencyMs: Math.round(elapsed * 100) / 100,
      };
    } catch (err) {
      const elapsed = performance.now() - start;
      recordLatency(elapsed);
      stats.upstreamErrors += 1;
      stats.lastError = err instanceof Error ? err.message : String(err);

      if (cached && now - cached.fetchedAt <= staleTtlMs) {
        stats.staleFallbacks += 1;
        return {
          data: cached.data,
          cacheStatus: 'STALE_FALLBACK',
          fetchedAt: new Date(cached.fetchedAt).toISOString(),
          upstreamLatencyMs: Math.round(elapsed * 100) / 100,
          warning: stats.lastError,
        };
      }

      const fallbackData = fallbackPayloadBuilder ? fallbackPayloadBuilder() : null;
      if (fallbackData) {
        stats.snapshotFallbacks += 1;
        return {
          data: fallbackData,
          cacheStatus: 'SNAPSHOT_FALLBACK',
          fetchedAt: snapshot?.seededAt || new Date(now).toISOString(),
          upstreamLatencyMs: Math.round(elapsed * 100) / 100,
          warning: stats.lastError,
        };
      }

      throw err;
    }
  }

  async function getTrendingPools(limit = 20) {
    const safeLimit = clampLimit(limit);
    const result = await fetchJsonWithFallback(
      'trending_pools',
      '/trending_pools?include=base_token,quote_token,dex',
      () => snapshot?.trending || { data: [], included: [] },
    );

    const includedMap = buildIncludedLookup(result.data?.included || []);
    const pools = (result.data?.data || [])
      .slice(0, safeLimit)
      .map((pool) => enrichPool(pool, includedMap));

    return {
      attribution: COINGECKO_ATTRIBUTION,
      mode: config.mode,
      cacheStatus: result.cacheStatus,
      fetchedAt: result.fetchedAt,
      upstreamLatencyMs: result.upstreamLatencyMs,
      count: pools.length,
      pools,
      ...(result.warning ? { warning: result.warning } : {}),
    };
  }

  async function getNewPools(limit = 20) {
    const safeLimit = clampLimit(limit);
    const result = await fetchJsonWithFallback(
      'new_pools',
      '/new_pools?include=base_token,quote_token,dex',
      () => snapshot?.newPools || { data: [], included: [] },
    );

    const includedMap = buildIncludedLookup(result.data?.included || []);
    const pools = (result.data?.data || [])
      .slice(0, safeLimit)
      .map((pool) => enrichPool(pool, includedMap))
      .sort((a, b) => b.risk.score - a.risk.score || b.metrics.reserveUsd - a.metrics.reserveUsd);

    return {
      attribution: COINGECKO_ATTRIBUTION,
      mode: config.mode,
      cacheStatus: result.cacheStatus,
      fetchedAt: result.fetchedAt,
      upstreamLatencyMs: result.upstreamLatencyMs,
      count: pools.length,
      pools,
      ...(result.warning ? { warning: result.warning } : {}),
    };
  }

  async function getTokenOrPoolRisk(address) {
    // Try direct pool lookup first or token lookup, supporting both mint and pool addresses cleanly.
    let resolvedType = 'token';
    let tokenMeta = null;
    let selectedPoolRaw = null;
    let includedList = [];
    let metaSource = null;

    // 1. Check token endpoint first
    try {
      const tokenRes = await fetchJsonWithFallback(
        `token:${address}`,
        `/tokens/${encodeURIComponent(address)}?include=top_pools`,
        () => {
          if (snapshot?.sampleToken?.data?.attributes?.address === address) return snapshot.sampleToken;
          return null;
        },
      );
      if (tokenRes?.data?.data?.attributes) {
        metaSource = tokenRes;
        tokenMeta = tokenRes.data.data.attributes;
        includedList = tokenRes.data.included || [];
        const topPoolId = tokenRes.data.data.relationships?.top_pools?.data?.[0]?.id;
        selectedPoolRaw = includedList.find((i) => i.type === 'pool' && i.id === topPoolId) ||
          includedList.find((i) => i.type === 'pool') ||
          null;
      }
    } catch {
      // Fall through to pool / cached lookup
    }

    // 2. Check live in-memory cached trending/newPools before firing another upstream request if baseToken matched
    if (!selectedPoolRaw) {
      const cachedMatch = findPoolInCache(cache, address);
      if (cachedMatch) {
        resolvedType = cachedMatch.matchedBy;
        selectedPoolRaw = cachedMatch.data;
        includedList = cachedMatch.included;
        metaSource = {
          cacheStatus: 'CACHE_POOL_LOOKUP',
          fetchedAt: new Date(cachedMatch.fetchedAt).toISOString(),
          upstreamLatencyMs: 0,
        };
      }
    }

    // 3. Try direct pool endpoint
    if (!selectedPoolRaw) {
      try {
        const poolRes = await fetchJsonWithFallback(
          `pool:${address}`,
          `/pools/${encodeURIComponent(address)}?include=base_token,quote_token,dex`,
          () => findPoolInSnapshot(snapshot, address),
        );
        if (poolRes?.data?.data?.attributes) {
          resolvedType = poolRes.data.matchedBy || 'pool';
          metaSource = poolRes;
          selectedPoolRaw = poolRes.data.data;
          includedList = poolRes.data.included || [];
        }
      } catch {
        // Fall through to snapshot search
      }
    }

    // 3. Final resilient fallback if an unknown address fails live lookup
    if (!selectedPoolRaw) {
      const snapFallback = findPoolInSnapshot(snapshot, address) || (snapshot?.trending?.data?.[0]
        ? { data: snapshot.trending.data[0], included: snapshot.trending.included || [] }
        : null);

      if (snapFallback?.data) {
        selectedPoolRaw = snapFallback.data;
        includedList = snapFallback.included || [];
        metaSource = {
          cacheStatus: 'SNAPSHOT_FALLBACK',
          fetchedAt: snapshot?.seededAt || new Date().toISOString(),
          upstreamLatencyMs: 0,
          warning: `Address ${address} not indexed by upstream; serving closest resilient snapshot`,
        };
      }
    }

    const includedMap = buildIncludedLookup(includedList);
    const enriched = selectedPoolRaw ? enrichPool(selectedPoolRaw, includedMap) : null;
    const poolAddress = enriched?.poolAddress || address;

    // Fetch 24h OHLCV candles for the resolved pool
    let ohlcvList = [];
    let ohlcvCacheStatus = 'SKIPPED';
    if (poolAddress) {
      try {
        const ohlcvRes = await fetchJsonWithFallback(
          `ohlcv:${poolAddress}`,
          `/pools/${encodeURIComponent(poolAddress)}/ohlcv/hour?limit=24`,
          () => snapshot?.sampleOhlcv || { data: { attributes: { ohlcv_list: [] } } },
        );
        ohlcvCacheStatus = ohlcvRes.cacheStatus;
        ohlcvList = (ohlcvRes.data?.data?.attributes?.ohlcv_list || []).map((row) => ({
          timestamp: row[0],
          open: row[1],
          high: row[2],
          low: row[3],
          close: row[4],
          volumeUsd: row[5],
        }));
      } catch {
        ohlcvList = [];
      }
    }

    return {
      attribution: COINGECKO_ATTRIBUTION,
      mode: config.mode,
      queryAddress: address,
      resolvedAs: resolvedType,
      cacheStatus: metaSource?.cacheStatus || 'SNAPSHOT_FALLBACK',
      ohlcvCacheStatus,
      fetchedAt: metaSource?.fetchedAt || new Date().toISOString(),
      upstreamLatencyMs: metaSource?.upstreamLatencyMs ?? 0,
      token: tokenMeta
        ? {
            address: tokenMeta.address,
            name: tokenMeta.name,
            symbol: tokenMeta.symbol,
            decimals: tokenMeta.decimals,
            priceUsd: Number(tokenMeta.price_usd || 0),
            fdvUsd: tokenMeta.fdv_usd ? Number(tokenMeta.fdv_usd) : null,
            marketCapUsd: tokenMeta.market_cap_usd ? Number(tokenMeta.market_cap_usd) : null,
            totalReserveUsd: tokenMeta.total_reserve_in_usd ? Number(tokenMeta.total_reserve_in_usd) : null,
            imageUrl: tokenMeta.image_url || null,
            coingeckoCoinId: tokenMeta.coingecko_coin_id || null,
          }
        : enriched?.baseToken || null,
      pool: enriched,
      ohlcv24h: ohlcvList,
      ...(metaSource?.warning ? { warning: metaSource.warning } : {}),
    };
  }

  function getStats() {
    const total = stats.cacheHits + stats.cacheMisses;
    return {
      ...stats,
      cacheEntries: cache.size,
      cacheHitRate: total > 0 ? Math.round((stats.cacheHits / total) * 10_000) / 10_000 : 0,
    };
  }

  return {
    config,
    getTrendingPools,
    getNewPools,
    getTokenOrPoolRisk,
    getStats,
  };
}

function matchPoolInBundle(bundle, address) {
  if (!bundle?.data) return null;
  for (const p of bundle.data) {
    if (p.attributes?.address === address) {
      return { data: p, included: bundle.included || [], matchedBy: 'pool' };
    }
    const baseId = p.relationships?.base_token?.data?.id;
    if (baseId === `solana_${address}` || baseId === address) {
      return { data: p, included: bundle.included || [], matchedBy: 'token' };
    }
  }
  return null;
}

function findPoolInCache(cache, address) {
  for (const key of ['trending_pools', 'new_pools']) {
    const entry = cache.get(key);
    if (!entry) continue;
    const hit = matchPoolInBundle(entry.data, address);
    if (hit) {
      return { ...hit, fetchedAt: entry.fetchedAt };
    }
  }
  return null;
}

function findPoolInSnapshot(snapshot, address) {
  if (!snapshot) return null;
  for (const listKey of ['trending', 'newPools']) {
    const hit = matchPoolInBundle(snapshot[listKey], address);
    if (hit) return hit;
  }
  return null;
}

function clampLimit(limit) {
  const num = Number(limit);
  if (!Number.isFinite(num) || num <= 0) return 20;
  return Math.min(50, Math.floor(num));
}
