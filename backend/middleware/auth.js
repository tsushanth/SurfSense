import crypto from 'crypto';
import { supabase } from '../supabase.js';
import { noteServerError } from '../serverErrors.js';
import { logger } from '../logger.js';

/**
 * Hash an API key using SHA-256
 */
export function hashApiKey(apiKey) {
    return crypto.createHash('sha256').update(apiKey).digest('hex');
}

/**
 * Generate a new API key (returned to client once on registration)
 */
export function generateApiKey() {
    return crypto.randomBytes(32).toString('hex');
}

/**
 * Authentication middleware: validates Bearer token against stored API key hashes.
 * Attaches req.clientId and req.clientType on success.
 */
export async function authenticateClient(req, res, next) {
    const authHeader = req.headers.authorization;
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
        return res.status(401).json({ error: 'Missing or invalid authorization header', code: 'AUTH_MISSING' });
    }

    const token = authHeader.substring(7);
    if (!token || token.length < 16) {
        return res.status(401).json({ error: 'Invalid API key format', code: 'AUTH_INVALID_FORMAT' });
    }

    const tokenHash = hashApiKey(token);

    try {
        const { data: client, error } = await supabase
            .from('extension_clients')
            .select('client_id, client_type, client_name')
            .eq('api_key_hash', tokenHash)
            .single();

        // PGRST116 = no row. Any other error says nothing about the key, and clients discard it on a 401.
        if (error && error.code !== 'PGRST116') {
            logger.error({ code: error.code }, 'API key lookup failed');
            reportFailure('auth-middleware-db', new Error('API key lookup failed'));
            return res.status(503).json({ error: 'Authentication service unavailable' });
        }

        if (!client) {
            return res.status(401).json({ error: 'Invalid API key', code: 'AUTH_INVALID_KEY' });
        }

        req.clientId = client.client_id;
        req.clientType = client.client_type;
        req.clientName = client.client_name;
        next();
    } catch (err) {
        logger.error({ err }, 'Auth middleware error');
        noteServerError(req, err);
        return res.status(500).json({ error: 'Authentication service unavailable' });
    }
}
