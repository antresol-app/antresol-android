package app.antresol.core.sendto

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.Offer

/** The server calls of «Продолжить на TV» (`/api/sendto/...`); [AntresolClient.sendToApi] is the real one. */
interface SendToApi {
    /** This TV's offer; null when there is none. */
    suspend fun pending(): Offer?

    suspend fun accept(id: Long): AcceptedOffer

    suspend fun decline(id: Long)
}

fun AntresolClient.sendToApi(): SendToApi = object : SendToApi {
    private val client = this@sendToApi

    override suspend fun pending() = client.pendingOffer()
    override suspend fun accept(id: Long) = client.acceptOffer(id)
    override suspend fun decline(id: Long) = client.declineOffer(id)
}
