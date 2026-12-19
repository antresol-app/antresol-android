package app.antresol.core.together

import kotlin.math.pow

// The balance of the film and the voices («Фильм ↔ Голоса»), the same numbers on every platform. One number b in [0, 1]
// (the viewer's slider, kept on this device only) sets both how loud the others' voices are and how far the film goes down
// while somebody speaks.

/** The preference's key (`together.balance`): this device's balance, never sent to the server or to the others. */
const val BALANCE_KEY = "together.balance"

/** The balance a device starts with: the middle of the slider. */
const val BALANCE_DEFAULT = 0.5

/** [balance] kept in 0..1 (anything that is not a number is the middle). */
fun clampBalance(balance: Double): Double = if (balance.isNaN()) BALANCE_DEFAULT else balance.coerceIn(0.0, 1.0)

private fun dbToGain(db: Double): Double = 10.0.pow(db / 20.0)

/** The others' voices in dB: −2 at b = 0, +4 at the middle, +10 at b = 1. */
fun voiceGainDb(balance: Double): Double = -2.0 + 12.0 * clampBalance(balance)

/** The film's dip in dB while another member speaks: −6 at b = 0, −20 at the middle, −34 at b = 1. */
fun duckGainDb(balance: Double): Double = -6.0 - 28.0 * clampBalance(balance)

/** The film's dip in dB while only this device's own voice speaks: half of [duckGainDb] (−3, −10, −17). */
fun selfDuckGainDb(balance: Double): Double = duckGainDb(balance) / 2.0

/**
 * The gain of each of the others' voices (linear, 1.0 = as it arrives): ×0.794 at b = 0, ×1.585 at the middle, ×3.162 at
 * b = 1. Above 1 it boosts, so the voice has to pass a limiter (see `LiveKitRoomClient` for what the platform gives).
 */
fun voiceGain(balance: Double): Double = dbToGain(voiceGainDb(balance))

/** The film's gain while another member speaks (linear, 1.0 = as the viewer set it): ×0.501, ×0.1, ×0.0200. */
fun duckGain(balance: Double): Double = dbToGain(duckGainDb(balance))

/** The film's gain while only this device's own voice speaks: ×0.708, ×0.316, ×0.141. */
fun selfDuckGain(balance: Double): Double = dbToGain(selfDuckGainDb(balance))
