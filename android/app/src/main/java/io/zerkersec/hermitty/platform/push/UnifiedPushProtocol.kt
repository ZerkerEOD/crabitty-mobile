package io.zerkersec.hermitty.platform.push

/**
 * The UnifiedPush Android connector protocol, written from the published specification
 * (https://unifiedpush.org/, "Android" specification pages) as remembered: no connector
 * library is cached (mobile.md 3.1, 8.4) and no network was available to re-read it.
 *
 * EVERY constant below is **Unverified** (owner item O14) and must be checked against the
 * specification text and one real distributor (ntfy, NextPush, Sunup, ...) at the first device
 * test. Confidence per constant:
 *   [sure]   seen in many connector and distributor sources
 *   [likely] remembered from the AND_2/AND_3 specification revisions
 *   [unsure] a guess at an exact spelling; behaviour degrades gracefully if wrong
 *
 * Flow: the app sends REGISTER (explicit broadcast to the distributor's package) with a random
 * connector token; the distributor answers with NEW_ENDPOINT (or REGISTRATION_FAILED) to the
 * app's package; each push arrives as MESSAGE carrying the raw body POSTed to the endpoint
 * (the RFC 8291 record); the app may acknowledge it with MESSAGE_ACK. UNREGISTER/UNREGISTERED
 * end the registration.
 */
object UnifiedPushProtocol {
    // ---- app → distributor (actions the distributor's receiver declares) ----

    /** [sure] Registration request; also the action used to discover installed distributors. */
    const val ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"

    /** [sure] Ends a registration. */
    const val ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"

    /** [likely] Acknowledges a delivered MESSAGE by its id (AND_2 and later). */
    const val ACTION_MESSAGE_ACK = "org.unifiedpush.android.distributor.MESSAGE_ACK"

    // ---- distributor → app (actions of our exported receiver; the manifest lists the same) ----

    /** [sure] A new or unchanged push endpoint for a connector token. */
    const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"

    /** [sure] The distributor refused the registration. */
    const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"

    /** [sure] The registration ended (asked for, or by the distributor). */
    const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"

    /** [sure] A push. */
    const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"

    // ---- extras ----

    /** [sure] String: the connector token chosen by the app, in every message both ways. */
    const val EXTRA_TOKEN = "token"

    /** [sure] String: the app's package name in REGISTER (older revisions identify the app by it). */
    const val EXTRA_APPLICATION = "application"

    /**
     * [likely] PendingIntent in REGISTER, UNREGISTER and MESSAGE_ACK: lets the distributor
     * learn the sending app's package from `creatorPackage` instead of trusting
     * [EXTRA_APPLICATION] (AND_2).
     */
    const val EXTRA_PI = "pi"

    /** [likely] String: a short description of the registration, shown by some distributors. */
    const val EXTRA_MESSAGE_DESCRIPTION = "message"

    /** [likely] ArrayList<String>: requested features (see [FEATURE_BYTES_MESSAGE]). */
    const val EXTRA_FEATURES = "features"

    /** [unsure] String: the server's VAPID public key, base64url (AND_3). Ignored by older distributors. */
    const val EXTRA_VAPID = "vapid"

    /** [sure] String: the push endpoint URL in NEW_ENDPOINT. */
    const val EXTRA_ENDPOINT = "endpoint"

    /** [sure] ByteArray: the raw body of the push in MESSAGE. */
    const val EXTRA_BYTES_MESSAGE = "bytesMessage"

    /** [likely] String: the message id in MESSAGE, echoed in MESSAGE_ACK. */
    const val EXTRA_MESSAGE_ID = "id"

    /** [likely] String: the failure reason in REGISTRATION_FAILED (for example `NETWORK`, `ACTION_REQUIRED`, `VAPID_REQUIRED`). */
    const val EXTRA_REASON = "reason"

    /** [likely] The feature asking for binary bodies in [EXTRA_BYTES_MESSAGE] (AND_1 distributors). */
    const val FEATURE_BYTES_MESSAGE = "org.unifiedpush.android.distributor.feature.BYTES_MESSAGE"

    /**
     * [unsure] Action of the never-sent intent inside [EXTRA_PI]; only its creator matters,
     * so the exact string does not affect a distributor.
     */
    const val PI_ACTION = "org.unifiedpush.android.connector.IDENTITY"

    /** Bounds on what the receiver accepts (our choice). */
    const val MAX_TOKEN_CHARS = 128
    const val MAX_MESSAGE_ID_CHARS = 256
}
