import express from 'express';
import dotenv from 'dotenv';
import cors from 'cors';
import rateLimit from 'express-rate-limit';

dotenv.config();

import { supabase } from './supabase.js';
import { logger } from './logger.js';
import { categorizeLocally, lookupStatic, matchByPattern } from './categorizer.js';
import { fetchPlayCategory } from './playStore.js';
import { createCategorizer } from './categorize.js';
import { authenticateClient, generateApiKey, hashApiKey } from './middleware/auth.js';
import pLimit from 'p-limit';
import { withDeadline } from './deadline.js';
import {
    initiateLinking,
    completeLinking,
    unlinkClients,
    getLinkedClients,
    LinkingError,
    normalizeLinkingCode,
} from './linkingFunctions.js';
import { canReadSummary, isPartyToLink } from './authz.js';
import { reportRouteError, reportFailure, reportUserFailure, reportCrash } from './failureReporter.js';
import { createUserFailures } from './userFailures.js';
import { isRobotClientName } from './robotClients.js';
import { createOutageMonitor } from './outageMonitor.js';
import { touchLastActive } from './lastActive.js';
import { normalizeClientType } from './clientType.js';
import { rateLimitKey } from './rateLimitKey.js';
import { usageAccessReport } from './usageAccessReport.js';
import { recordLinkEvent } from './linkEvents.js';

const app = express();
const port = process.env.PORT || 8080;

// Trust proxy — the app runs behind Fly's proxy so express-rate-limit reads X-Forwarded-For
app.set('trust proxy', 1);

// --- CORS: restrict to allowed origins ---
const allowedOrigins = process.env.CORS_ORIGINS
    ? process.env.CORS_ORIGINS.split(',').map(o => o.trim())
    : [];

app.use(cors({
    origin: (origin, callback) => {
        // Allow requests with no origin (mobile apps, curl, server-to-server)
        if (!origin) return callback(null, true);
        // Allow Chrome extensions (chrome-extension:// scheme)
        if (origin.startsWith('chrome-extension://')) return callback(null, true);
        // Check against whitelist
        if (allowedOrigins.length === 0 || allowedOrigins.includes(origin)) {
            return callback(null, true);
        }
        callback(new Error('Not allowed by CORS'));
    },
    methods: ['GET', 'POST'],
    allowedHeaders: ['Content-Type', 'Authorization'],
}));

// --- Body parsing (Express 5 built-in, replaces body-parser) ---
app.use(express.json({ limit: '1mb' }));

// Per device: refused and failing requests, and the success after them, for the owner's daily digest. A synced summary also proves that
// Usage Access is on, which ends an earlier refusal of it. The device id goes out only with REPORT_USER_REF=1 (see failureReporter.js).
app.use(createUserFailures({
    report: reportUserFailure,
    // Test robots and emulators are left out (see robotClients.js).
    userOf: (req) => (isRobotClientName(req.clientName) ? undefined : req.clientId),
    tell5xx: true,
    ends: { 'POST /submit-category-summary': ['usage_access_refused'] },
}).express());

// --- Rate Limiting ---
const generalLimiter = rateLimit({
    windowMs: 60 * 1000,
    max: 100,
    keyGenerator: rateLimitKey,
    standardHeaders: true,
    legacyHeaders: false,
    message: { error: 'Too many requests, please try again later', code: 'RATE_LIMITED' },
});

const categorizeLimiter = rateLimit({
    windowMs: 60 * 1000,
    max: 30,
    keyGenerator: rateLimitKey,
    standardHeaders: true,
    legacyHeaders: false,
    message: { error: 'Rate limit exceeded for category lookups', code: 'RATE_LIMITED' },
});

const linkingLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 5,
    keyGenerator: rateLimitKey,
    standardHeaders: true,
    legacyHeaders: false,
    message: { error: 'Too many linking attempts, please try again later', code: 'LINKING_RATE_LIMITED' },
});

// Ceiling on wrong linking codes from all callers together, so guessing from many addresses stays bounded.
const linkingFailureCeiling = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 100,
    skipSuccessfulRequests: true,
    keyGenerator: () => 'all',
    standardHeaders: false,
    legacyHeaders: false,
    message: { error: 'Too many linking attempts, please try again later', code: 'LINKING_RATE_LIMITED' },
});

// An app sends at most a handful of these in its life; the cap keeps one caller from filling the failure reporter.
const usageAccessLimiter = rateLimit({
    windowMs: 15 * 60 * 1000,
    max: 10,
    keyGenerator: rateLimitKey,
    standardHeaders: true,
    legacyHeaders: false,
    message: { error: 'Too many reports, please try again later', code: 'RATE_LIMITED' },
});

app.use(generalLimiter);

// --- Helper: validate UUID-like string ---
function isValidClientId(id) {
    return typeof id === 'string' && id.length >= 8 && id.length <= 128;
}

// --- Categorization (no LLM): see categorize.js ---
const CATEGORY_BUDGET_MS = 12000; // per-item budget; slow lookups yield 'Other' but still populate the cache when they finish
const playLimit = pLimit(6); // cap concurrent Play Store fetches across all requests
const playEnabled = process.env.PLAY_LOOKUP_ENABLED !== 'false';
if (!playEnabled) {
    logger.warn('Play Store lookup disabled (PLAY_LOOKUP_ENABLED=false); packages fall back to regex or Other');
}

// A provider-wide Play Store failure otherwise degrades silently (everything becomes "Other").
const playMonitor = createOutageMonitor({
    onOutage: ({ errors, total }) => reportFailure('play-lookup-outage', new Error('Play Store lookups are failing'), { errors: String(errors), total: String(total) }),
});
const playLookup = async (pkg) => {
    try {
        const result = await playLimit(() => fetchPlayCategory(pkg));
        if (result.status !== 'invalid') playMonitor.record(result.status === 'error');
        return result;
    } catch (err) {
        playMonitor.record(true);
        throw err;
    }
};

const categorize = createCategorizer({
    cache: {
        async get(key) {
            const { data, error } = await supabase
                .from('domain_categories')
                .select('category')
                .eq('domain', key)
                .maybeSingle();
            if (error) throw error;
            return data?.category ?? null;
        },
        async set(key, category) {
            const { error } = await supabase
                .from('domain_categories')
                .upsert({ domain: key, category }, { onConflict: 'domain' });
            if (error) throw error;
        },
    },
    local: categorizeLocally,
    curatedPackage: (pkg) => lookupStatic(pkg, true),
    patternPackage: (pkg) => matchByPattern(pkg, true),
    play: playEnabled
        ? playLookup
        : async () => ({ status: 'error' }),
    logger,
});

// ==========================================
// PUBLIC ROUTES (no auth required)
// ==========================================

app.get('/health', async (req, res) => {
    try {
        const { error } = await supabase.from('domain_categories').select('domain').limit(1)
            .abortSignal(AbortSignal.timeout(10000));
        if (error) throw error;
        res.json({ status: 'ok', db: 'ok' });
    } catch (err) {
        logger.error({ err: err.message }, 'Health check: database unreachable');
        reportFailure('health-db-unreachable', err);
        res.status(503).json({ status: 'degraded', db: 'error' });
    }
});

/**
 * POST /register-client
 * Registers a new client or returns existing client info.
 * Returns an API key on first registration (store it — it won't be shown again).
 */
app.post('/register-client', async (req, res) => {
    try {
        const { clientId, clientType, clientName } = req.body;

        if (!clientId || !isValidClientId(clientId)) {
            return res.status(400).json({ error: 'Valid clientId is required (8-128 characters)', code: 'INVALID_CLIENT_ID' });
        }

        const resolvedType = normalizeClientType(clientType);
        const resolvedName = typeof clientName === 'string' ? clientName.substring(0, 255) : 'UNKNOWN';

        // Check if client already exists
        const { data: existing, error: fetchError } = await supabase
            .from('extension_clients')
            .select('client_id, created_at, last_active, notification_enabled, api_key_hash')
            .eq('client_id', clientId)
            .single();

        if (fetchError && fetchError.code !== 'PGRST116') throw fetchError;

        if (existing) {
            // If client exists but has no API key (pre-auth migration), generate one
            if (!existing.api_key_hash) {
                const apiKey = generateApiKey();
                const apiKeyHash = hashApiKey(apiKey);

                await supabase
                    .from('extension_clients')
                    .update({ last_active: new Date().toISOString(), api_key_hash: apiKeyHash })
                    .eq('client_id', clientId);

                logger.info({ clientId }, 'Generated API key for pre-existing client');

                return res.json({
                    success: true,
                    message: 'Client updated with API key',
                    apiKey,
                    client: {
                        id: existing.client_id,
                        createdAt: existing.created_at,
                        lastActive: existing.last_active,
                        notificationEnabled: existing.notification_enabled || false,
                    }
                });
            }

            // Update last_active
            await supabase
                .from('extension_clients')
                .update({ last_active: new Date().toISOString() })
                .eq('client_id', clientId);

            return res.json({
                success: true,
                message: 'Client already registered',
                client: {
                    id: existing.client_id,
                    createdAt: existing.created_at,
                    lastActive: existing.last_active,
                    notificationEnabled: existing.notification_enabled || false,
                }
            });
        }

        // New client: generate API key
        const apiKey = generateApiKey();
        const apiKeyHash = hashApiKey(apiKey);
        const now = new Date().toISOString();

        const { error: insertError } = await supabase
            .from('extension_clients')
            .insert({
                client_id: clientId,
                client_type: resolvedType,
                client_name: resolvedName,
                notification_enabled: false,
                created_at: now,
                last_active: now,
                api_key_hash: apiKeyHash,
            });

        if (insertError) throw insertError;

        logger.info({ clientId, clientType: resolvedType }, 'New client registered');

        return res.status(201).json({
            success: true,
            message: 'Client created',
            apiKey,
            client: {
                id: clientId,
                createdAt: now,
                lastActive: now,
                notificationEnabled: false,
            }
        });

    } catch (error) {
        logger.error({ err: error.message, clientId: req.body?.clientId }, 'Client registration error');
        reportRouteError(req, error);
        res.status(500).json({ error: 'Failed to register client' });
    }
});

// Keep legacy GET /client/:id for backward compatibility during migration
app.get('/client/:id', async (req, res) => {
    try {
        const { id } = req.params;
        const { clientType, clientName } = req.query;

        if (!id || !isValidClientId(id)) {
            return res.status(400).json({ error: 'Valid client ID is required', code: 'INVALID_CLIENT_ID' });
        }

        const { data: existing, error: fetchError } = await supabase
            .from('extension_clients')
            .select('*')
            .eq('client_id', id)
            .single();

        if (fetchError && fetchError.code !== 'PGRST116') throw fetchError;

        if (!existing) {
            const resolvedType = normalizeClientType(clientType);
            const resolvedName = typeof clientName === 'string' ? clientName.substring(0, 255) : 'UNKNOWN';
            const apiKey = generateApiKey();
            const apiKeyHash = hashApiKey(apiKey);
            const now = new Date().toISOString();

            const { error: insertError } = await supabase
                .from('extension_clients')
                .insert({
                    client_id: id,
                    client_type: resolvedType,
                    client_name: resolvedName,
                    notification_enabled: false,
                    created_at: now,
                    last_active: now,
                    api_key_hash: apiKeyHash,
                });

            if (insertError) throw insertError;

            logger.info({ clientId: id, clientType: resolvedType }, 'New client registered via legacy endpoint');

            return res.status(201).json({
                success: true,
                message: 'Client created',
                apiKey,
                client: {
                    id,
                    createdAt: now,
                    lastActive: now,
                    notificationEnabled: false,
                }
            });
        }

        // If client exists but has no API key (pre-auth migration), generate one
        if (!existing.api_key_hash) {
            const apiKey = generateApiKey();
            const apiKeyHash = hashApiKey(apiKey);

            await supabase
                .from('extension_clients')
                .update({ last_active: new Date().toISOString(), api_key_hash: apiKeyHash })
                .eq('client_id', id);

            logger.info({ clientId: id }, 'Generated API key for pre-existing client via legacy endpoint');

            return res.json({
                success: true,
                apiKey,
                client: {
                    id: existing.client_id,
                    createdAt: existing.created_at,
                    lastActive: existing.last_active,
                    notificationEnabled: existing.notification_enabled || false,
                }
            });
        }

        res.json({
            success: true,
            client: {
                id: existing.client_id,
                createdAt: existing.created_at,
                lastActive: existing.last_active,
                notificationEnabled: existing.notification_enabled || false,
            }
        });

    } catch (error) {
        logger.error({ err: error.message, clientId: req.params.id }, 'Client fetch error');
        reportRouteError(req, error);
        res.status(500).json({ error: 'Failed to fetch client data' });
    }
});

// ==========================================
// AUTHENTICATED ROUTES (require API key)
// ==========================================

app.post('/get-category-mapping', authenticateClient, categorizeLimiter, async (req, res) => {
    const domains = req.body?.domains || [];
    const packages = req.body?.packages || [];

    // Input validation
    if (!Array.isArray(domains) || !Array.isArray(packages)) {
        return res.status(400).json({ error: 'domains and packages must be arrays', code: 'INVALID_LISTS' });
    }
    if (domains.length > 100 || packages.length > 100) {
        return res.status(400).json({ error: 'Maximum 100 items per array', code: 'TOO_MANY_ITEMS' });
    }
    const invalidDomain = domains.find(d => typeof d !== 'string' || d.length > 255);
    const invalidPackage = packages.find(p => typeof p !== 'string' || p.length > 255);
    if (invalidDomain || invalidPackage) {
        return res.status(400).json({ error: 'Each item must be a string under 255 characters', code: 'INVALID_ITEM' });
    }

    const response = {};

    // Process all items with concurrency limit (max 5 at once per request)
    const limit = pLimit(5);
    const allItems = [
        ...domains.map(d => ({ input: d, isPackage: false })),
        ...packages.map(p => ({ input: p, isPackage: true }))
    ];

    const results = await Promise.allSettled(
        allItems.map(({ input, isPackage }) =>
            withDeadline(limit(() => categorize(input, isPackage)), CATEGORY_BUDGET_MS, 'Other'))
    );

    allItems.forEach(({ input }, index) => {
        const result = results[index];
        response[input] = result.status === 'fulfilled' ? result.value : 'Other';
    });

    res.json(response);
});

/**
 * POST /usage-access-refused  { reason, device, android, appVersion }
 * The Android app says the user did not turn Usage Access on. Nothing is stored; one failure report (flow
 * usage_access_refused, no client id) goes to the reporter, which dedupes and counts them. The opposite outcome needs no
 * call: a phone with access submits its first summary at once.
 */
app.post('/usage-access-refused', authenticateClient, usageAccessLimiter, (req, res) => {
    const report = usageAccessReport(req.body);
    if (!report) {
        return res.status(400).json({ error: 'Valid reason is required', code: 'INVALID_REASON' });
    }
    reportFailure('usage_access_refused', new Error(`Usage access not granted: ${report.reason}`), report.context, req.clientId);
    res.status(202).json({ status: 'recorded' });
});

app.post('/submit-category-summary', authenticateClient, async (req, res) => {
    const { timestamp, categorySummary, userId } = req.body;

    if (!timestamp || !categorySummary || !userId) {
        return res.status(400).json({ error: 'Missing required fields: timestamp, categorySummary, userId', code: 'MISSING_FIELDS' });
    }

    // Validate userId matches authenticated client
    if (userId !== req.clientId) {
        return res.status(403).json({ error: 'userId does not match authenticated client', code: 'USER_ID_MISMATCH' });
    }

    // Validate timestamp
    const parsedDate = new Date(timestamp);
    if (isNaN(parsedDate.getTime())) {
        return res.status(400).json({ error: 'Invalid timestamp format', code: 'INVALID_TIMESTAMP' });
    }

    // Validate categorySummary is an object with valid keys
    if (typeof categorySummary !== 'object' || Array.isArray(categorySummary)) {
        return res.status(400).json({ error: 'categorySummary must be an object', code: 'INVALID_CATEGORY_SUMMARY' });
    }

    try {
        const day = parsedDate.toISOString().split('T')[0];

        const { error } = await supabase
            .from('daily_summaries')
            .upsert({
                user_id: userId,
                day,
                timestamp,
                summary: categorySummary
            }, { onConflict: 'user_id,day' });

        if (error) throw error;

        await touchLastActive(supabase, req.clientId, logger);
        res.json({ status: 'success' });
    } catch (err) {
        logger.error({ err: err.message, userId }, 'Failed to submit category summary');
        reportRouteError(req, err);
        res.status(500).json({ error: 'Failed to save summary' });
    }
});

app.get('/get-summary-history', authenticateClient, async (req, res) => {
    const { day, userId } = req.query;

    if (!userId || !/^\d{4}-\d{2}-\d{2}$/.test(day)) {
        return res.status(400).json({ error: 'Missing or invalid userId/day. Day must be in YYYY-MM-DD format.', code: 'INVALID_DAY' });
    }

    try {
        if (userId !== req.clientId) {
            const linked = await getLinkedClients(req.clientId);
            if (!canReadSummary(req.clientId, userId, linked.map(c => c.clientId))) {
                return res.status(403).json({ error: 'Not authorized to read this device', code: 'NOT_AUTHORIZED_DEVICE' });
            }
        }

        const { data, error } = await supabase
            .from('daily_summaries')
            .select('timestamp, user_id, summary')
            .eq('user_id', userId)
            .eq('day', day)
            .single();

        if (error && error.code !== 'PGRST116') throw error;

        if (!data) {
            return res.json([]);
        }

        res.json([{
            timestamp: data.timestamp,
            userId: data.user_id,
            summary: data.summary
        }]);
    } catch (err) {
        logger.error({ err: err.message, userId, day }, 'Failed to fetch summary history');
        reportRouteError(req, err);
        res.status(500).json({ error: 'Failed to retrieve summary data' });
    }
});

app.post('/track-usage', authenticateClient, async (req, res) => {
    const { userId, timestamp, usage } = req.body;

    if (!userId || !timestamp || !usage) {
        return res.status(400).json({ error: 'Missing required fields: userId, timestamp, usage', code: 'MISSING_FIELDS' });
    }

    if (userId !== req.clientId) {
        return res.status(403).json({ error: 'userId does not match authenticated client', code: 'USER_ID_MISMATCH' });
    }

    // Validate usage fields are numbers
    const llmCall = Number(usage.llmCall) || 0;
    const cost = Number(usage.cost) || 0;
    if (llmCall < 0 || cost < 0) {
        return res.status(400).json({ error: 'Usage values cannot be negative', code: 'NEGATIVE_USAGE' });
    }

    const parsedTimestamp = new Date(timestamp);
    if (isNaN(parsedTimestamp.getTime())) {
        return res.status(400).json({ error: 'Invalid timestamp format', code: 'INVALID_TIMESTAMP' });
    }

    try {
        // Atomic upsert via Supabase RPC to avoid race conditions
        const { error } = await supabase.rpc('upsert_usage_log', {
            p_user_id: userId,
            p_calls: llmCall,
            p_cost: cost,
            p_last_active: parsedTimestamp.toISOString(),
        });

        if (error) throw error;

        await touchLastActive(supabase, req.clientId, logger);
        res.json({ status: 'success', userId });
    } catch (error) {
        logger.error({ err: error.message, userId }, 'Failed to track usage');
        reportRouteError(req, error);
        res.status(500).json({ error: 'Failed to track usage' });
    }
});

// Scoped usage endpoint: only returns the authenticated client's own data
app.get('/usage', authenticateClient, async (req, res) => {
    try {
        const { data, error } = await supabase
            .from('usage_logs')
            .select('*')
            .eq('user_id', req.clientId)
            .single();

        if (error && error.code !== 'PGRST116') throw error;

        if (!data) {
            return res.json({});
        }

        res.json({
            totalCalls: data.total_calls,
            totalCost: data.total_cost,
            lastActive: data.last_active,
            id: data.tracking_id
        });
    } catch (error) {
        logger.error({ err: error.message, clientId: req.clientId }, 'Failed to fetch usage');
        reportRouteError(req, error);
        res.status(500).json({ error: 'Failed to retrieve usage data' });
    }
});

app.post('/initiate-linking', authenticateClient, async (req, res) => {
    try {
        const { clientId } = req.body;

        if (!clientId || !isValidClientId(clientId)) {
            return res.status(400).json({ success: false, error: 'Valid clientId is required', code: 'INVALID_CLIENT_ID' });
        }

        if (clientId !== req.clientId) {
            return res.status(403).json({ success: false, error: 'clientId does not match authenticated client', code: 'CLIENT_ID_MISMATCH' });
        }

        const { code, reused } = await initiateLinking(clientId);
        await recordLinkEvent('code_created', req, reused ? 'reused' : undefined);
        res.json({ success: true, code });
    } catch (error) {
        logger.error({ err: error.message }, 'Failed to initiate linking');
        reportRouteError(req, error);
        res.status(500).json({ success: false, error: 'Failed to generate linking code' });
    }
});

app.post('/complete-linking', authenticateClient, linkingLimiter, linkingFailureCeiling, async (req, res) => {
    try {
        const { clientId, mobileClientId } = req.body;
        const code = normalizeLinkingCode(req.body.code);
        const resolvedClientId = clientId || mobileClientId;

        if (!resolvedClientId || !isValidClientId(resolvedClientId)) {
            return res.status(400).json({ success: false, error: 'Valid clientId is required', code: 'INVALID_CLIENT_ID' });
        }

        if (resolvedClientId !== req.clientId) {
            return res.status(403).json({ success: false, error: 'clientId does not match authenticated client', code: 'CLIENT_ID_MISMATCH' });
        }

        // Validate code is exactly 6 numeric digits
        if (!code || !/^\d{6}$/.test(code)) {
            return res.status(400).json({ success: false, error: 'Code must be exactly 6 numeric digits', code: 'INVALID_CODE_FORMAT' });
        }

        const { success, linkedWith, created } = await completeLinking(resolvedClientId, code);
        await recordLinkEvent(created ? 'linked' : 'relinked', req);
        res.json({ success, linkedWith });
    } catch (error) {
        if (error instanceof LinkingError) {
            await recordLinkEvent('code_rejected', req, error.code);
            return res.status(error.status).json({ success: false, error: error.message, code: error.code });
        }
        logger.error({ err: error.message }, 'Failed to complete linking');
        reportRouteError(req, error);
        res.status(500).json({ success: false, error: 'Failed to complete device linking' });
    }
});

app.post('/unlink-device', authenticateClient, async (req, res) => {
    try {
        const { clientIdA, clientIdB } = req.body;

        if (!clientIdA || !clientIdB || !isValidClientId(clientIdA) || !isValidClientId(clientIdB)) {
            return res.status(400).json({ success: false, error: 'Both clientIdA and clientIdB are required', code: 'INVALID_CLIENT_PAIR' });
        }

        if (!isPartyToLink(req.clientId, clientIdA, clientIdB)) {
            return res.status(403).json({ success: false, error: 'Not authorized to unlink these devices', code: 'NOT_AUTHORIZED_UNLINK' });
        }

        await unlinkClients(clientIdA, clientIdB);
        await recordLinkEvent('unlinked', req);
        res.json({ success: true });
    } catch (error) {
        logger.error({ err: error.message }, 'Failed to unlink device');
        reportRouteError(req, error);
        res.status(500).json({ success: false, error: 'Failed to unlink device' });
    }
});

app.get('/get-linked-clients', authenticateClient, async (req, res) => {
    try {
        const { clientId } = req.query;

        if (!clientId || !isValidClientId(clientId)) {
            return res.status(400).json({ success: false, error: 'Valid clientId is required', code: 'INVALID_CLIENT_ID' });
        }

        if (clientId !== req.clientId) {
            return res.status(403).json({ success: false, error: 'clientId does not match authenticated client', code: 'CLIENT_ID_MISMATCH' });
        }

        const linkedClients = await getLinkedClients(clientId);

        res.json({
            success: true,
            data: {
                count: linkedClients.length,
                clients: linkedClients
            }
        });
    } catch (error) {
        logger.error({ err: error.message, clientId: req.query.clientId }, 'Failed to fetch linked clients');
        reportRouteError(req, error);
        res.status(500).json({ success: false, error: 'Failed to fetch linked clients' });
    }
});

// NOTE: Cleanup endpoints removed. Use Supabase pg_cron for scheduled cleanup:
//   SELECT cron.schedule('cleanup-expired-codes', '*/15 * * * *', 'SELECT cleanup_expired_linking_codes()');
//   SELECT cron.schedule('cleanup-inactive-links', '0 3 * * *', 'SELECT cleanup_inactive_links()');

// Express 5 forwards rejected async handlers here; without it they would only print to the default handler.
app.use((err, req, res, next) => {
    const status = err.status || err.statusCode || 500;
    if (status >= 500) logger.error({ err: err.message }, 'Unhandled request error');
    reportRouteError(req, err, status);
    if (res.headersSent) return next(err);
    res.status(status).json(status >= 500
        ? { error: 'Internal server error', code: 'INTERNAL_ERROR' }
        : { error: 'Bad request', code: 'BAD_REQUEST' });
});

process.on('unhandledRejection', (reason) => {
    logger.error({ err: String(reason) }, 'Unhandled promise rejection');
    reportFailure('unhandledRejection', reason);
});
process.on('uncaughtException', async (err) => {
    logger.error({ err: err.message }, 'Uncaught exception');
    await reportCrash('uncaughtException', err);
    process.exit(1);
});

app.listen(port, () => {
    logger.info({ port }, 'Server listening');
});
