package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.CardCall
import app.antresol.core.model.RunResult
import app.antresol.core.model.WayStateResponse
import app.antresol.core.model.WayStep

/** The server calls of a search card (the `x/app` protocol); [AntresolClient.cardsApi] is the real one. */
interface CardsApi {
    suspend fun step(addonId: String, call: CardCall): WayStep
    suspend fun run(addonId: String, call: CardCall): RunResult

    /** The state of the ways for the card [ref]. */
    suspend fun state(addonId: String, ref: String): WayStateResponse

    suspend fun cancel(addonId: String, call: CardCall): RunResult
}

fun AntresolClient.cardsApi(): CardsApi = object : CardsApi {
    private val client = this@cardsApi

    override suspend fun step(addonId: String, call: CardCall) = client.cardStep(addonId, call)
    override suspend fun run(addonId: String, call: CardCall) = client.cardRun(addonId, call)
    override suspend fun state(addonId: String, ref: String) = client.cardState(addonId, ref)
    override suspend fun cancel(addonId: String, call: CardCall) = client.cardCancel(addonId, call)
}
