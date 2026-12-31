package app.antresol.tv.homechannels

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.TvContractCompat.Channels
import app.antresol.tv.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** The store with androidx.tvprovider's own builders and helper, against a TV provider that keeps its rows in memory. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TvProviderStoreTest {
    /** Channels and preview programs as columns by row id; [refuse] makes every update of a channel fail. */
    class MemoryTvProvider : ContentProvider() {
        val tables = mutableMapOf<String, LinkedHashMap<Long, ContentValues>>()
        val channelUpdates = mutableListOf<ContentValues>()
        var refuse: RuntimeException? = null
        private var nextId = 7L

        private fun table(uri: Uri) = tables.getOrPut(uri.pathSegments.first()) { LinkedHashMap() }
        private fun ids(uri: Uri) = uri.pathSegments.getOrNull(1)?.let { listOf(it.toLong()) } ?: table(uri).keys.toList()

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor =
            MatrixCursor(projection).apply {
                val channel = uri.getQueryParameter("channel")?.toLong()
                ids(uri).mapNotNull { id -> table(uri)[id] }
                    .filter { channel == null || it.getAsLong("channel_id") == channel }
                    .forEach { row -> addRow(projection!!.map { row[it] }) }
            }

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = nextId++
            table(uri)[id] = ContentValues(values).apply { put("_id", id) }
            return ContentUris.withAppendedId(uri, id)
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
            if (uri.pathSegments.first() == "channel") {
                refuse?.let { throw it }
                channelUpdates += ContentValues(values)
            }
            return ids(uri).count { id -> table(uri)[id]?.putAll(values) != null }
        }

        override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = ids(uri).count { table(uri).remove(it) != null }
    }

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var provider: MemoryTvProvider
    private var name = "Antresol"
    private var description = "New in the library"

    private fun store() = TvProviderStore(context, HomeChannelPrefs(context), { name }, { description })
    private fun channel() = provider.tables.getValue("channel").values.single()

    @Before
    fun setUp() {
        provider = Robolectric.setupContentProvider(MemoryTvProvider::class.java, TvContractCompat.AUTHORITY)
        HomeChannelPrefs(context).channelId = null
    }

    @Test
    fun aNewTextReachesTheChannelAndNothingElseOfItIsWritten() {
        val made = store().ensureChannel()!!
        // The system's own columns, and one of the app's.
        channel().apply {
            put(Channels.COLUMN_BROWSABLE, 1)
            put(Channels.COLUMN_INTERNAL_PROVIDER_FLAG1, 5L)
        }
        val before = ContentValues(channel())

        name = "Антресоль"
        description = "Новое в медиатеке"
        assertEquals(made.id, store().ensureChannel()!!.id)

        assertEquals("Антресоль", channel().getAsString(Channels.COLUMN_DISPLAY_NAME))
        assertEquals("Новое в медиатеке", channel().getAsString(Channels.COLUMN_DESCRIPTION))
        assertEquals(setOf(Channels.COLUMN_DISPLAY_NAME, Channels.COLUMN_DESCRIPTION), provider.channelUpdates.single().keySet())
        val texts = setOf(Channels.COLUMN_DISPLAY_NAME, Channels.COLUMN_DESCRIPTION)
        fun rest(row: ContentValues) = (row.keySet() - texts).associateWith { row[it] }
        assertEquals(rest(before), rest(channel()))
        assertTrue(channel().getAsString(Channels.COLUMN_APP_LINK_INTENT_URI).contains(MainActivity::class.java.name))
    }

    @Test
    fun theSameTextWritesNothing() {
        store().ensureChannel()
        store().ensureChannel()
        assertTrue(provider.channelUpdates.isEmpty())
    }

    @Test
    fun aChannelThatRefusesItsNewTextStillGetsItsPrograms() {
        val made = store().ensureChannel()!!
        name = "Антресоль"
        for (failure in listOf(SecurityException("no"), IllegalStateException("no"))) {
            provider.refuse = failure
            val state = store().ensureChannel()
            assertEquals(made.id, state!!.id)
        }
        val spec = HomeMapper.channel(snapshot(movies = listOf(card(1)))).single().copy(posterUri = "content://x/1")
        store().applyChannel(made.id, Plan(add = listOf(spec)))
        assertEquals(listOf(spec.key), store().storedChannel(made.id).map { it.key })

        // The next run tries the text again.
        provider.refuse = null
        store().ensureChannel()
        assertEquals("Антресоль", channel().getAsString(Channels.COLUMN_DISPLAY_NAME))
    }
}
