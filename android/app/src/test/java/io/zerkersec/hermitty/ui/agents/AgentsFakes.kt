package io.zerkersec.hermitty.ui.agents

import io.zerkersec.hermitty.core.AgentSession
import io.zerkersec.hermitty.core.AgentState
import io.zerkersec.hermitty.core.AgentsChannelInterface
import io.zerkersec.hermitty.core.AgentsEvents
import io.zerkersec.hermitty.core.PermissionRequest
import io.zerkersec.hermitty.core.TranscriptEntry
import io.zerkersec.hermitty.core.TranscriptKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** Test doubles for the agents view model. No native library is loaded by any of them. */

const val HOST = "0123456789abcdef0123456789abcdef"

fun session(
    id: String,
    state: AgentState = AgentState.WORKING,
    updated: ULong = 0UL,
    readOnly: Boolean = false,
    title: String = "title $id",
) = AgentSession(id = id, agent = "agent", title = title, cwd = "/work", state = state, readOnly = readOnly, updatedMs = updated)

fun request(id: String, agentSession: String = "a", expires: ULong = 10_000UL, canAnswer: Boolean = true, tool: String = "Bash") =
    PermissionRequest(id = id, agentSession = agentSession, tool = tool, inputSummary = "ls", expiresMs = expires, canAnswer = canAnswer)

fun entry(time: ULong, text: String = "t$time", kind: TranscriptKind = TranscriptKind.TEXT, role: String = "assistant") =
    TranscriptEntry(role = role, kind = kind, text = text, timeMs = time)

/** A channel whose answers the test sets and whose calls it records. */
class FakeChannel(
    var admin: Boolean = false,
    var sessionList: List<AgentSession> = emptyList(),
    var pendingList: List<PermissionRequest> = emptyList(),
) : AgentsChannelInterface {
    val transcripts = HashMap<String, List<TranscriptEntry>>()
    val subscribed = ArrayList<String>()
    val unsubscribed = ArrayList<String>()
    val loadMoreCalls = ArrayList<String>()
    val decisions = ArrayList<Pair<String, Boolean>>()
    val prompts = ArrayList<Pair<String, String>>()
    var transcriptReads = 0
    var closed = 0
    var decideError: Throwable? = null
    var promptError: Throwable? = null

    override fun canDecide(): Boolean = admin
    override fun closeChannel() { // INTERFACE-RENAME (AgentsChannel.close_channel)
        closed++
    }

    override fun decide(id: String, allow: Boolean) {
        decideError?.let { throw it }
        decisions += id to allow
    }

    override fun loadMore(agentSession: String) {
        loadMoreCalls += agentSession
    }

    override fun pending(): List<PermissionRequest> = pendingList

    override fun prompt(agentSession: String, text: String) {
        promptError?.let { throw it }
        prompts += agentSession to text
    }

    override fun sessions(): List<AgentSession> = sessionList

    override fun subscribe(agentSession: String) {
        subscribed += agentSession
    }

    override fun transcript(agentSession: String): List<TranscriptEntry> {
        transcriptReads++
        return transcripts[agentSession] ?: emptyList()
    }

    override fun unsubscribe(agentSession: String) {
        unsubscribed += agentSession
    }
}

/** An opener the test drives: immediate result, an error, or a result it completes later. */
class FakeOpener : AgentsOpener {
    val events = ArrayList<AgentsEvents>()
    var hosts = ArrayList<String>()
    var next: suspend () -> AgentsChannelInterface = { FakeChannel() }

    override suspend fun open(host: String, events: AgentsEvents): AgentsChannelInterface {
        hosts += host
        this.events += events
        return next()
    }

    val last: AgentsEvents get() = events.last()

    fun returns(channel: AgentsChannelInterface) {
        next = { channel }
    }

    fun fails(error: Throwable) {
        next = { throw error }
    }

    fun deferred(): CompletableDeferred<AgentsChannelInterface> {
        val d = CompletableDeferred<AgentsChannelInterface>()
        next = { d.await() }
        return d
    }
}

/** Runs coroutines and UI posts at once, on the calling thread. */
fun controller(opener: AgentsOpener, link: AgentsDeepLink? = null): AgentsController =
    AgentsController(
        host = HOST,
        opener = opener,
        scope = CoroutineScope(Dispatchers.Unconfined),
        post = UiPoster { it() },
        link = link,
    )
