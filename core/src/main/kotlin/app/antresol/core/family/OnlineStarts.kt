package app.antresol.core.family

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.model.OnlineStart

/**
 * Takes the member's place of [start] as this profile's own (`POST /api/title/{kind}/{tmdbId}/adopt`), when it has one. A
 * member with no place to continue from any more (404: they finished it, or went elsewhere) is no error: the run goes on
 * from this profile's own record. An addon's own refusal (409) or silence (502) is: nothing starts.
 */
suspend fun AntresolClient.takePlace(start: OnlineStart) {
    val from = start.adoptFrom ?: return
    try {
        adoptTitle(start.kind, start.tmdbId, from, start.addonId)
    } catch (e: ApiException) {
        if (e.status != 404) throw e
    }
}
