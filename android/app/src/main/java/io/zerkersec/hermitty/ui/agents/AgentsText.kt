package io.zerkersec.hermitty.ui.agents

import io.zerkersec.hermitty.core.AgentState
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.ui.app.errorDetail
import io.zerkersec.hermitty.core.PermissionOutcome
import io.zerkersec.hermitty.core.TranscriptKind

/**
 * Every sentence the agents screens show (mobile.md 5.6). Kept in one place so the wording
 * guard (16) and a later move into string resources see them together. Text that comes from
 * the core (agent titles, transcript text, tool names, reasons) is already sanitised by it
 * (11.1) and is shown as plain text, never as markup.
 */
object AgentsText {
    const val TITLE = "Agents"
    const val BACK = "Back"
    const val RETRY = "Try again"
    const val RECONNECT = "Reconnect"
    const val OPENING = "Connecting…"
    const val EMPTY = "No agent sessions on this host. Agents started on the host appear here."
    const val NO_TRANSCRIPT = "No transcript yet."
    const val LOAD_OLDER = "Load older entries"
    const val LOADING_OLDER = "Loading older entries"
    const val ALLOW = "Allow"
    const val DENY = "Deny"
    const val SENDING = "Sending"
    const val EXPIRED = "This request has run out of time."
    const val ADMIN_ONLY = "Approvals need an admin pairing"
    const val ADMIN_ONLY_DETAIL =
        "This device can see requests but cannot answer them. Answer in the agent's terminal or on a device paired as admin."
    const val PROMPT_LABEL = "Message to the agent"
    const val PROMPT_SEND = "Send"
    const val PROMPT_VIEW_ONLY = "This device has view-only access to this agent."
    const val PROMPT_ENDED = "This agent session has ended."
    const val SESSION_GONE = "The agent session from the notification has ended."
    const val REQUEST_GONE =
        "The request from the notification is no longer waiting. It was answered, ran out of time, or went back to the agent's terminal."
    const val SHOW_MORE = "Show more"
    const val SHOW_LESS = "Show less"
    const val DISMISS = "Dismiss"
    const val OPEN_TRANSCRIPT = "Open transcript"
    const val CHANNEL_CLOSED = "The connection to the host's agents closed."

    fun state(state: AgentState): String = when (state) {
        AgentState.WORKING -> "Working"
        AgentState.WAITING -> "Waiting for input"
        AgentState.ATTENTION -> "Needs attention"
        AgentState.FINISHED -> "Finished"
        AgentState.ENDED -> "Ended"
        AgentState.UNKNOWN -> "Unknown"
    }

    fun kind(kind: TranscriptKind): String = when (kind) {
        TranscriptKind.TEXT -> "Message"
        TranscriptKind.TOOL_CALL -> "Tool call"
        TranscriptKind.TOOL_RESULT -> "Tool result"
        TranscriptKind.THINKING -> "Thinking"
    }

    fun pendingCount(n: Int): String = if (n == 1) "1 request waiting" else "$n requests waiting"

    fun endsIn(seconds: Long): String = when {
        seconds >= 120 -> "Ends in ${seconds / 60} minutes"
        seconds >= 60 -> "Ends in 1 minute"
        seconds == 1L -> "Ends in 1 second"
        else -> "Ends in $seconds seconds"
    }

    fun stateLabel(text: String): String = "State: $text"

    fun allow(tool: String): String = "$ALLOW $tool"

    fun deny(tool: String): String = "$DENY $tool"

    fun requestTitle(tool: String): String = "Permission request: $tool"

    /** What happened to a request, as one sentence. */
    fun outcome(tool: String, outcome: PermissionOutcome): String = when (outcome) {
        PermissionOutcome.ALLOW -> "$tool was allowed."
        PermissionOutcome.DENY -> "$tool was denied."
        PermissionOutcome.TIMEOUT -> "The request for $tool ran out of time; the agent asks in its terminal."
        PermissionOutcome.NO_WATCHER -> "The request for $tool went back to the agent's terminal."
        PermissionOutcome.OTHER -> "The request for $tool ended."
    }

    fun channelClosed(reason: String): String =
        if (reason.isBlank()) CHANNEL_CLOSED else "$CHANNEL_CLOSED $reason"

    /** `on_result`'s operations: exactly these two (mobile.md 11.2). */
    const val OP_DECIDE = "decide"
    const val OP_PROMPT = "prompt"

    /** A failed [OP_DECIDE] or [OP_PROMPT] reported by `on_result`; null for any other op. */
    fun operationFailed(op: String, message: String): String? {
        val what = when (op) {
            OP_DECIDE -> "The answer was not accepted."
            OP_PROMPT -> "The message was not delivered."
            else -> return null
        }
        return if (message.isBlank()) what else "$what $message"
    }

    /**
     * A plain sentence for any failure of a binding call (SHELL-RULES: every call can fail with
     * the interface's error type). The core's own message is used where the interface says it
     * is a plain sentence (5.3 item 4); otherwise a fixed sentence.
     */
    fun error(t: Throwable): String = when (t) {
        is CoreException.NotImplemented -> "Agents are not available yet."
        is CoreException.ReadOnly -> "This device has view-only access to this host."
        is CoreException.NotPaired -> "This host is no longer paired with this device."
        is CoreException.KeyChanged -> "The host's identity changed. Pair with it again before connecting."
        is CoreException.Unreachable -> coreSentence(t) ?: "The host could not be reached."
        is CoreException.Refused -> coreSentence(t) ?: "The host refused the request."
        is CoreException.Expired -> coreSentence(t) ?: "Access to this host has expired. Pair with it again."
        is CoreException.Limited -> coreSentence(t) ?: "Too many requests. Try again in a moment."
        is CoreException.Invalid -> coreSentence(t) ?: "The request was not valid."
        is CoreException.Exists -> coreSentence(t) ?: "The host is already paired with another identity."
        is CoreException.Platform -> coreSentence(t) ?: "A system service on this phone failed."
        is CoreException.Storage -> coreSentence(t) ?: "The app's saved data could not be read."
        else -> "Something went wrong inside the app."
    }

    /** The core's sentence of a [CoreException] variant that carries one ([errorDetail]). */
    private fun coreSentence(t: Throwable): String? = errorDetail(t)?.trim()?.ifEmpty { null }
}
