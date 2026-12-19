package app.antresol.ui.together

/** Where a device keeps its film/voices balance (`together.balance`, 0..1); never sent to the server or to the others. */
interface TogetherBalanceStore {
    /** The balance kept, or null when none was ever set. */
    fun load(): Double?

    fun save(balance: Double)

    /** Kept in memory only (the default, and the tests'). */
    class Memory(private var value: Double? = null) : TogetherBalanceStore {
        override fun load(): Double? = value

        override fun save(balance: Double) {
            value = balance
        }
    }
}
