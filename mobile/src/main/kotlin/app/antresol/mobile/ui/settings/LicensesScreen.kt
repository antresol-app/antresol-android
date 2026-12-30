package app.antresol.mobile.ui.settings

import android.content.res.AssetManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.BackBar
import app.antresol.mobile.ui.LocalBottomBarPadding
import app.antresol.mobile.ui.components.PageGutter
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the notices of what the app ships with are in its assets. */
private const val NOTICE = "reader/NOTICE.txt"
private const val LICENSES = "reader/licenses"

/** The notices shipped in the APK: what each part is, then the licence texts, by paragraph. */
internal fun licenseParagraphs(assets: AssetManager): List<String> {
    fun paragraphs(path: String) = assets.open(path).use { it.reader().readText() }
        .split(Regex("\n[ \t]*\n"))
        .map(::reflow)
        .filter { it.isNotBlank() }
    val texts = assets.list(LICENSES).orEmpty().sorted()
    return paragraphs(NOTICE) + texts.flatMap { listOf(it.removeSuffix(".txt")) + paragraphs("$LICENSES/$it") }
}

/** A line at least this long was cut by the 80-column wrap; a shorter one ends where it was meant to. */
private const val WRAPPED = 60

/** The files are wrapped for a wide screen; a phone wraps them itself. */
internal fun reflow(paragraph: String): String {
    val text = StringBuilder()
    var previous = ""
    for (line in paragraph.trim('\n').lines()) {
        if (text.isNotEmpty()) text.append(if (previous.length < WRAPPED) '\n' else ' ')
        text.append(line.trim())
        previous = line
    }
    return text.toString()
}

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { licenseParagraphs(assets) } }
    Box(Modifier.fillMaxSize().background(AntresolColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("licenses"),
            contentPadding = PaddingValues(bottom = LocalBottomBarPadding.current.calculateBottomPadding() + AntresolSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                BackBar(onBack)
                Text(
                    stringResource(R.string.settings_licenses),
                    style = Antresol.typography.pageTitle,
                    modifier = Modifier.widthIn(max = ContentWidth).fillMaxWidth()
                        .padding(horizontal = PageGutter, vertical = AntresolSpacing.s)
                        .semantics { heading() },
                )
            }
            items(paragraphs) {
                Text(
                    it,
                    style = Antresol.typography.caption,
                    modifier = Modifier.widthIn(max = ContentWidth).fillMaxWidth().padding(horizontal = PageGutter, vertical = AntresolSpacing.xs),
                )
            }
        }
    }
}
