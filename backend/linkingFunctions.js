import crypto from 'crypto';
import { supabase } from './supabase.js';
import { logger } from './logger.js';
import { reportFailure } from './failureReporter.js';
import { withDeadline } from './deadline.js';

/** Expected, user-correctable linking failures. The route maps these to HTTP 400. */
class LinkingError extends Error {
    /** [code] is a stable machine-readable id the app maps to a localized message; [message] stays English for logs and old clients. */
    constructor(message, status = 400, code = 'LINKING_FAILED') {
        super(message);
        this.name = 'LinkingError';
        this.status = status;
        this.code = code;
    }
}

/**
 * Generates a cryptographically secure 6-digit linking code
 * @returns {string} 6-digit code
 */
function generateLinkingCode() {
    const buffer = crypto.randomBytes(4);
    const num = buffer.readUInt32BE(0) % 900000 + 100000;
    return num.toString();
}

const CODE_TTL_MS = 15 * 60 * 1000;
/** A code with at least this much time left is handed out again instead of a new one. */
const MIN_REUSE_LEFT_MS = 5 * 60 * 1000;

/**
 * Initiates a link request from one client.
 *
 * Keeps one code per client until it nears expiry: reopening the share screen (Android dialog, Chrome popup, which
 * closes whenever focus leaves it) used to upsert a new code and silently invalidate the one the user had already read
 * out or typed on the other device. Now the unexpired code comes back (with its original expiry) while it has at least
 * MIN_REUSE_LEFT_MS left; only then is a fresh 15-minute code made. If the lookup fails, a new code is made as before.
 * @param {string} clientId - ID of the client initiating the link
 * @returns {Promise<{code: string, reused: boolean}>}
 */
async function initiateLinking(clientId, now = Date.now()) {
    const { data: existing, error: readError } = await supabase
        .from('linking_requests')
        .select('code, expires_at')
        .eq('client_id', clientId)
        .maybeSingle();

    if (readError) {
        logger.warn({ err: readError.message }, 'Linking code lookup failed; making a new code');
    } else if (existing && typeof existing.code === 'string' &&
        new Date(existing.expires_at).getTime() - now >= MIN_REUSE_LEFT_MS) {
        logger.info({ clientId }, 'Linking code reused');
        return { code: existing.code, reused: true };
    }

    const code = generateLinkingCode();
    const expiresAt = new Date(now + CODE_TTL_MS).toISOString();

    const { error } = await supabase
        .from('linking_requests')
        .upsert({
            client_id: clientId,
            code,
            expires_at: expiresAt
        }, { onConflict: 'client_id' });

    if (error) throw new Error(`Failed to create linking request: ${error.message}`);

    logger.info({ clientId }, 'Linking code generated');
    return { code, reused: false };
}

/**
 * Six digits out of what the user typed or pasted: drops spaces, dashes and dots ("482 913", "482-913").
 * Anything else is returned unchanged so the format check still rejects it.
 */
function normalizeLinkingCode(raw) {
    if (typeof raw !== 'string') return raw;
    const stripped = raw.replace(/[\s.\-\u2010-\u2015]/g, '');
    return /^\d{6}$/.test(stripped) ? stripped : raw;
}

/**
 * Completes the linking using a 6-digit code
 * @param {string} otherClientId - ID of the client entering the code
 * @param {string} code - The linking code
 */
async function completeLinking(otherClientId, code) {
    // Find the linking request by code
    const { data: request, error: findError } = await supabase
        .from('linking_requests')
        .select('*')
        .eq('code', code)
        .single();

    if (findError && findError.code !== 'PGRST116') {
        throw new Error(`Failed to look up linking code: ${findError.message}`);
    }
    if (!request) {
        throw new LinkingError('Invalid or expired code', 400, 'LINK_CODE_INVALID');
    }

    // Check if expired
    if (new Date() > new Date(request.expires_at)) {
        await supabase
            .from('linking_requests')
            .delete()
            .eq('client_id', request.client_id);
        throw new LinkingError('Code expired', 400, 'LINK_CODE_EXPIRED');
    }

    if (request.client_id === otherClientId) {
        throw new LinkingError('Cannot link a device to itself', 400, 'LINK_SELF');
    }

    const initiatorClientId = request.client_id;

    // Canonical order to avoid duplicate link variations
    const [clientA, clientB] = [initiatorClientId, otherClientId].sort();

    // Create the link
    const { error: linkError } = await supabase
        .from('client_links')
        .insert({
            client_a: clientA,
            client_b: clientB
        });

    if (linkError) {
        // Check if it's a duplicate error (link already exists)
        if (linkError.code !== '23505') {
            throw new Error(`Failed to create link: ${linkError.message}`);
        }
    }

    // Delete the linking request
    await supabase
        .from('linking_requests')
        .delete()
        .eq('client_id', initiatorClientId);

    logger.info({ initiatorClientId, otherClientId }, 'Devices linked');
    return { success: true, linkedWith: initiatorClientId, created: !linkError };
}

/**
 * Removes a link between any two clients
 */
async function unlinkClients(clientId1, clientId2) {
    const [clientA, clientB] = [clientId1, clientId2].sort();

    const { error } = await supabase
        .from('client_links')
        .delete()
        .eq('client_a', clientA)
        .eq('client_b', clientB);

    if (error) throw new Error(`Failed to unlink clients: ${error.message}`);

    logger.info({ clientA, clientB }, 'Devices unlinked');
}

const LINK_TOUCH_DEADLINE_MS = 3000;
const TOUCH_TIMED_OUT = Symbol('touch-timed-out');

/**
 * Best-effort refresh of last_activity_at on every link involving clientId, so
 * cleanup_inactive_links() (30 days idle) only deletes pairings that are really unused.
 * Uses two .eq updates (no .or() filter string built from the id). Never throws.
 * Bounded by LINK_TOUCH_DEADLINE_MS; on timeout the writes keep running in the background
 * (withDeadline's race handles a later rejection, so it cannot become unhandled).
 */
async function touchLinks(clientId) {
    try {
        const now = new Date().toISOString();
        const results = await withDeadline(Promise.all([
            supabase.from('client_links').update({ last_activity_at: now }).eq('client_a', clientId),
            supabase.from('client_links').update({ last_activity_at: now }).eq('client_b', clientId)
        ]), LINK_TOUCH_DEADLINE_MS, TOUCH_TIMED_OUT);
        if (results === TOUCH_TIMED_OUT) {
            logger.warn('Link activity refresh timed out');
            reportFailure('link-activity-refresh-timeout', new Error('Link activity refresh timed out'));
            return;
        }
        for (const r of results) {
            if (r && r.error) { logger.warn({ err: r.error.message }, 'Failed to refresh link activity'); reportFailure('link-activity-refresh', r.error); }
        }
    } catch (err) {
        logger.warn({ err: err.message }, 'Failed to refresh link activity');
        reportFailure('link-activity-refresh', err);
    }
}

/**
 * Get all clients linked to the given one.
 * Uses batch query to avoid N+1 problem.
 */
async function getLinkedClients(clientId) {
    // Query both directions of the link
    const [resultA, resultB] = await Promise.all([
        supabase.from('client_links').select('client_b').eq('client_a', clientId),
        supabase.from('client_links').select('client_a').eq('client_b', clientId)
    ]);

    for (const r of [resultA, resultB]) {
        if (r.error) throw new Error('Failed to fetch linked clients: ' + r.error.message);
    }

    const linkedClientIds = [
        ...(resultA.data || []).map(row => row.client_b),
        ...(resultB.data || []).map(row => row.client_a)
    ];

    if (linkedClientIds.length === 0) return [];

    await touchLinks(clientId);

    // Single batch query instead of N individual queries
    const { data: clientsData, error: clientsError } = await supabase
        .from('extension_clients')
        .select('client_id, client_name, client_type')
        .in('client_id', linkedClientIds);

    if (clientsError) throw new Error('Failed to fetch linked clients: ' + clientsError.message);

    return (clientsData || []).map(c => ({
        clientId: c.client_id,
        clientName: c.client_name || 'Unknown',
        clientType: c.client_type || 'Unknown'
    }));
}

/**
 * Cleans up expired codes
 */
async function deleteExpiredLinkingCodes() {
    const { data, error } = await supabase
        .from('linking_requests')
        .delete()
        .lte('expires_at', new Date().toISOString())
        .select();

    if (error) throw new Error(`Failed to cleanup expired codes: ${error.message}`);

    return data?.length || 0;
}

/**
 * Clean up inactive links based on lastActivityAt (30 days)
 */
async function deleteInactiveLinks() {
    const cutoff = new Date(Date.now() - 30 * 24 * 60 * 60 * 1000).toISOString();

    const { data, error } = await supabase
        .from('client_links')
        .delete()
        .lt('last_activity_at', cutoff)
        .select();

    if (error) throw new Error(`Failed to cleanup inactive links: ${error.message}`);

    return data?.length || 0;
}

export {
    LinkingError,
    generateLinkingCode,
    normalizeLinkingCode,
    initiateLinking,
    completeLinking,
    unlinkClients,
    getLinkedClients,
    deleteExpiredLinkingCodes,
    deleteInactiveLinks
};
