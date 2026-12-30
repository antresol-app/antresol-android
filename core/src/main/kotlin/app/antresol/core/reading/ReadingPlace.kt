package app.antresol.core.reading

/**
 * Tells the reader's own moves from the page settling. Opening a book, rotating the screen and changing the type size all
 * make the page report a new position without anybody reading on; saving those would creep the stored place around.
 */
class ReadingPlace(start: ReadingPosition?) {
    /** Where to open the book again: where it was opened until the reader moves. */
    var anchor: ReadingPosition? = start
        private set
    private var moved = false

    /** The book is being opened or laid out anew. */
    fun settling() {
        moved = false
    }

    /** The reader turned a page or jumped somewhere. */
    fun userMoved() {
        moved = true
    }

    /** The book is to be at [position] now, without the reader having moved: another device read on. */
    fun take(position: ReadingPosition) {
        anchor = position
        moved = false
    }

    /** The page shows [position]: the position to save, or null while the reader has not moved. */
    fun shown(position: ReadingPosition): ReadingPosition? {
        if (!moved) return null
        anchor = position
        return position
    }
}
