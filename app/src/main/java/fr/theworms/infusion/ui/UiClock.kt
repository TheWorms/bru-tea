package fr.theworms.infusion.ui

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** L'heure des écrans. Remplacée seulement par les tests qui dessinent des captures : les mêmes à chaque construction. */
internal var uiClock: () -> Long = System::currentTimeMillis

internal fun uiTime(): LocalTime = Instant.ofEpochMilli(uiClock()).atZone(ZoneId.systemDefault()).toLocalTime()
