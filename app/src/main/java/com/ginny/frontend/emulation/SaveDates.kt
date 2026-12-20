package com.ginny.frontend.emulation

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Cómo se muestra la fecha de una partida guardada: «19/12/2026 19:37». */
object SaveDates {
    fun format(millis: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(millis))
}
