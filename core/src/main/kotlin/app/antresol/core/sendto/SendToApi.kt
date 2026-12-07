package app.antresol.core.sendto

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.Offer
import app.antresol.core.model.SendBody
import app.antresol.core.model.SendResult
import app.antresol.core.model.SendTarget

/** The server calls of «Продолжить на TV» (`/api/sendto/...`); [AntresolClient.sendToApi] is the real one. */
interface SendToApi {
    /** This TV's offer; null when there is none. */
    suspend fun pending(): Offer?

    suspend fun accept(id: Long): AcceptedOffer

    suspend fun decline(id: Long)

    /** The TVs this profile may send to, in the server's order (the last used first); empty on a server without offers. */
    suspend fun targets(): List<SendTarget>

    /** Sends a place to a TV. A TV that may not play it is refused with an [app.antresol.core.api.ApiException] (403) that carries the server's text. */
    suspend fun send(body: SendBody): SendResult
}

fun AntresolClient.sendToApi(): SendToApi = object : SendToApi {
    private val client = this@sendToApi

    override suspend fun pending() = client.pendingOffer()
    override suspend fun accept(id: Long) = client.acceptOffer(id)
    override suspend fun decline(id: Long) = client.declineOffer(id)
    override suspend fun targets() = client.sendTargets()
    override suspend fun send(body: SendBody) = client.sendOffer(body)
}
