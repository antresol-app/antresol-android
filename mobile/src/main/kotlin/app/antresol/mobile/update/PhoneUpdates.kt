package app.antresol.mobile.update

import app.antresol.ui.update.ServerUpdateModel
import app.antresol.ui.update.UpdateBanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The phone's «Доступно обновление»: Google Play's in-app update while Play offers one (its download, «Перезапустить»),
 * otherwise the latest release the server knows (Play does not tell a closed test's testers, nor a sideloaded install),
 * whose «Обновить» opens the Play page or the GitHub release.
 */
class PhoneUpdates(val play: AppUpdateModel, val server: ServerUpdateModel, scope: CoroutineScope) {
    val state: StateFlow<UpdateBanner> = combine(play.state, server.state) { fromPlay, fromServer ->
        if (fromPlay != UpdateBanner.Hidden) fromPlay else fromServer
    }.stateIn(scope, SharingStarted.Eagerly, UpdateBanner.Hidden)

    /** «Обновить»: Play's own flow when Play offers the update, the store or release page otherwise. */
    fun update() {
        if (play.state.value is UpdateBanner.Available) play.update() else server.update()
    }

    /** «Позже»: both put it off until a newer version. */
    fun later() {
        play.later()
        server.later()
    }

    fun restart() = play.restart()
}
