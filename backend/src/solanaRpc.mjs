/**
 * Solana JSON-RPC Client & Seeker Genesis Token (SGT) / SKR Checker.
 * Uses native fetch against Devnet / Mainnet-Beta RPCs with zero SDK bloat.
 */

export const SPL_TOKEN_PROGRAM_ID = 'TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA';
export const TOKEN_2022_PROGRAM_ID = 'TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb';
export const MEMO_PROGRAM_ID = 'MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr';

// Official Solana Mobile Seeker constants
export const SEEKER_SGT_GROUP_ADDRESS = 'GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te';
export const SEEKER_SKR_MINT_ADDRESS = 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3';

const BASE58_REGEX = /^[1-9A-HJ-NP-Za-km-z]{32,44}$/;
const LAMPORTS_PER_SOL = 1_000_000_000;

export function isValidSolanaAddress(address) {
  return typeof address === 'string' && BASE58_REGEX.test(address);
}

export function resolveClusterRpc(cluster = 'devnet', env = process.env) {
  const normalized = String(cluster || 'devnet').toLowerCase();
  if (normalized === 'mainnet' || normalized === 'mainnet-beta') {
    return {
      cluster: 'mainnet-beta',
      rpcUrl: env.SOLANA_MAINNET_RPC || 'https://api.mainnet-beta.solana.com',
    };
  }
  return {
    cluster: 'devnet',
    rpcUrl: env.SOLANA_DEVNET_RPC || 'https://api.devnet.solana.com',
  };
}

function parseExtraAddresses(value) {
  if (!value) return [];
  return String(value)
    .split(',')
    .map((s) => s.trim())
    .filter(isValidSolanaAddress);
}

export function createSolanaRpcClient(options = {}) {
  const env = options.env || process.env;
  const fetchFn = options.fetchFn || globalThis.fetch;
  const timeoutMs = Number(options.timeoutMs ?? 6_500);

  const extraSgtMints = new Set(parseExtraAddresses(env.SEEKER_SGT_MINTS));
  const extraSkrMints = new Set(parseExtraAddresses(env.SEEKER_SKR_MINTS));

  const healthStats = {
    rpcCalls: 0,
    rpcErrors: 0,
    lastLatencyMs: null,
    lastCluster: 'devnet',
    lastError: null,
  };

  async function rpcCall(rpcUrl, method, params = [], clusterLabel = 'devnet') {
    healthStats.rpcCalls += 1;
    healthStats.lastCluster = clusterLabel;
    const start = performance.now();
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);

    try {
      const res = await fetchFn(rpcUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          jsonrpc: '2.0',
          id: 1,
          method,
          params,
        }),
        signal: controller.signal,
      });

      const elapsed = performance.now() - start;
      healthStats.lastLatencyMs = Math.round(elapsed * 100) / 100;

      if (!res.ok) {
        throw new Error(`Solana RPC HTTP ${res.status} on ${method}`);
      }
      const body = await res.json();
      if (body.error) {
        throw new Error(`Solana RPC error ${body.error.code}: ${body.error.message}`);
      }
      return {
        result: body.result,
        latencyMs: healthStats.lastLatencyMs,
      };
    } catch (err) {
      const elapsed = performance.now() - start;
      healthStats.lastLatencyMs = Math.round(elapsed * 100) / 100;
      healthStats.rpcErrors += 1;
      healthStats.lastError = err instanceof Error ? err.message : String(err);
      throw err;
    } finally {
      clearTimeout(timer);
    }
  }

  async function getLatestBlockhash(cluster = 'devnet') {
    const target = resolveClusterRpc(cluster, env);
    const { result, latencyMs } = await rpcCall(
      target.rpcUrl,
      'getLatestBlockhash',
      [{ commitment: 'confirmed' }],
      target.cluster,
    );

    return {
      cluster: target.cluster,
      rpcUrl: target.rpcUrl,
      blockhash: result?.value?.blockhash || null,
      lastValidBlockHeight: result?.value?.lastValidBlockHeight || null,
      memoProgramId: MEMO_PROGRAM_ID,
      latencyMs,
    };
  }

  async function fetchTokenAccounts(rpcUrl, pubkey, programId, clusterLabel) {
    const { result } = await rpcCall(
      rpcUrl,
      'getTokenAccountsByOwner',
      [pubkey, { programId }, { encoding: 'jsonParsed' }],
      clusterLabel,
    );
    return result?.value || [];
  }

  async function detectSgtGroupMembership(rpcUrl, token2022Accounts, clusterLabel) {
    const candidateMints = [];
    for (const acc of token2022Accounts) {
      const info = acc?.account?.data?.parsed?.info;
      const amount = Number(info?.tokenAmount?.uiAmount ?? 0);
      const decimals = Number(info?.tokenAmount?.decimals ?? 0);
      const mint = info?.mint;
      if (!mint) continue;
      if (extraSgtMints.has(mint) && amount > 0) {
        return { verified: true, mints: [mint], method: 'env-sgt-mint-allowlist' };
      }
      if (decimals === 0 && amount >= 1) {
        candidateMints.push(mint);
      }
    }

    if (candidateMints.length === 0) {
      return { verified: false, mints: [], method: 'token-2022-group-check' };
    }

    const { result } = await rpcCall(
      rpcUrl,
      'getMultipleAccounts',
      [candidateMints.slice(0, 50), { encoding: 'jsonParsed' }],
      clusterLabel,
    );

    const matchedMints = [];
    const accounts = result?.value || [];
    for (let i = 0; i < accounts.length; i++) {
      const extensions = accounts[i]?.data?.parsed?.info?.extensions || [];
      const hasSgtGroup = extensions.some(
        (ext) =>
          ext?.extension === 'groupMemberPointer' &&
          (ext?.state?.groupAddress === SEEKER_SGT_GROUP_ADDRESS ||
            ext?.state?.authority === SEEKER_SGT_GROUP_ADDRESS) ||
          (ext?.extension === 'tokenGroupMember' && ext?.state?.group === SEEKER_SGT_GROUP_ADDRESS),
      );
      if (hasSgtGroup) {
        matchedMints.push(candidateMints[i]);
      }
    }

    return {
      verified: matchedMints.length > 0,
      mints: matchedMints,
      method: 'token-2022-group-check',
    };
  }

  async function getWalletSeekerStatus(pubkey, optionsArg = {}) {
    const clusterArg = optionsArg.cluster || 'devnet';
    const judgeDemo = Boolean(optionsArg.judgeDemo);
    const target = resolveClusterRpc(clusterArg, env);

    const [balRes, splAccounts, t22Accounts] = await Promise.all([
      rpcCall(target.rpcUrl, 'getBalance', [pubkey, { commitment: 'confirmed' }], target.cluster),
      fetchTokenAccounts(target.rpcUrl, pubkey, SPL_TOKEN_PROGRAM_ID, target.cluster),
      fetchTokenAccounts(target.rpcUrl, pubkey, TOKEN_2022_PROGRAM_ID, target.cluster),
    ]);

    const lamports = Number(balRes.result?.value ?? 0);
    const solBalance = lamports / LAMPORTS_PER_SOL;
    const allTokenAccounts = [...splAccounts, ...t22Accounts];

    const nonZeroTokens = allTokenAccounts
      .map((acc) => {
        const info = acc?.account?.data?.parsed?.info;
        return {
          mint: info?.mint || null,
          amount: Number(info?.tokenAmount?.uiAmount ?? 0),
          decimals: Number(info?.tokenAmount?.decimals ?? 0),
        };
      })
      .filter((t) => t.mint && t.amount > 0);

    // Check SKR holdings on the queried cluster
    let skrHolding = nonZeroTokens.find(
      (t) => t.mint === SEEKER_SKR_MINT_ADDRESS || extraSkrMints.has(t.mint),
    );
    let sgtCheck = await detectSgtGroupMembership(target.rpcUrl, t22Accounts, target.cluster);

    // SGT & SKR are canonical Mainnet-Beta Solana Mobile assets; if queried on Devnet without demo toggle,
    // also surface a clear cluster distinction (and optionally probe mainnet read-only if requested).
    let mainnetCrossCheck = null;
    if (target.cluster === 'devnet' && optionsArg.checkMainnetSeeker !== false && !judgeDemo) {
      try {
        const mainnet = resolveClusterRpc('mainnet-beta', env);
        const [mnSpl, mnT22] = await Promise.all([
          fetchTokenAccounts(mainnet.rpcUrl, pubkey, SPL_TOKEN_PROGRAM_ID, 'mainnet-beta'),
          fetchTokenAccounts(mainnet.rpcUrl, pubkey, TOKEN_2022_PROGRAM_ID, 'mainnet-beta'),
        ]);
        const mnTokens = [...mnSpl, ...mnT22].map((acc) => {
          const info = acc?.account?.data?.parsed?.info;
          return {
            mint: info?.mint || null,
            amount: Number(info?.tokenAmount?.uiAmount ?? 0),
          };
        });
        const mnSkr = mnTokens.find((t) => t.mint === SEEKER_SKR_MINT_ADDRESS && t.amount > 0);
        const mnSgt = await detectSgtGroupMembership(mainnet.rpcUrl, mnT22, 'mainnet-beta');
        mainnetCrossCheck = {
          checked: true,
          hasSgt: mnSgt.verified,
          sgtMints: mnSgt.mints,
          hasSkr: Boolean(mnSkr),
          skrBalance: mnSkr?.amount ?? 0,
        };
      } catch (err) {
        mainnetCrossCheck = {
          checked: false,
          error: err instanceof Error ? err.message : String(err),
        };
      }
    }

    const realSgtVerified = Boolean(sgtCheck.verified || mainnetCrossCheck?.hasSgt);
    const realSkrBalance = skrHolding?.amount ?? mainnetCrossCheck?.skrBalance ?? 0;
    const realHasSkr = realSkrBalance > 0;

    return {
      pubkey,
      cluster: target.cluster,
      solBalance,
      lamports,
      splTokenCount: allTokenAccounts.length,
      nonZeroTokenCount: nonZeroTokens.length,
      seeker: {
        hasSgt: judgeDemo ? true : realSgtVerified,
        sgtMints: sgtCheck.mints.length > 0 ? sgtCheck.mints : mainnetCrossCheck?.sgtMints || [],
        sgtGroupAddress: SEEKER_SGT_GROUP_ADDRESS,
        hasSkr: judgeDemo ? true : realHasSkr,
        skrBalance: judgeDemo && !realHasSkr ? 1000 : realSkrBalance,
        skrMintAddress: SEEKER_SKR_MINT_ADDRESS,
        verifiedCluster: sgtCheck.verified || Boolean(skrHolding)
          ? target.cluster
          : mainnetCrossCheck?.hasSgt || mainnetCrossCheck?.hasSkr
            ? 'mainnet-beta'
            : target.cluster,
        isJudgeDemoOverride: judgeDemo,
        note: judgeDemo
          ? 'Judge Demo Mode active (simulated Seeker SGT/SKR holder badge for Fake Wallet testing).'
          : target.cluster === 'devnet'
            ? 'Balance & SPL accounts read from Devnet; SGT/SKR verified across Devnet + Mainnet-Beta.'
            : 'All balances and SGT/SKR checks read directly from Mainnet-Beta.',
        mainnetCrossCheck,
      },
      latencyMs: balRes.latencyMs,
    };
  }

  function getHealth() {
    return { ...healthStats };
  }

  return {
    getLatestBlockhash,
    getWalletSeekerStatus,
    getHealth,
  };
}
