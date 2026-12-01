package ec.edu.uleam.navigator.ui.voice

import ec.edu.uleam.navigator.ui.map.GeoPoint
import ec.edu.uleam.navigator.ui.map.RouteProgressCalc
import kotlin.math.cos
import kotlin.math.hypot

/** Un paso de la ruta: la maniobra y a cuántos metros del inicio (medidos sobre la línea dibujada) ocurre. */
data class Paso(val alongM: Double, val maniobra: Maniobra)

/** Lo que falta para la próxima maniobra: se muestra en la tarjeta y se dice por voz. */
data class Siguiente(val maniobra: Maniobra, val distanciaM: Double, val restanteM: Double, val indice: Int)

/**
 * Navegación paso a paso: "Avanza 40 metros y gira a la derecha".
 * Lógica pura (sin Android): la usan la tarjeta de navegación (siempre) y la guía por voz (si está activa).
 */
object TurnByTurn {
    /** Margen (m) para dar por pasada una maniobra. */
    const val PASADA_M = 3.0

    fun titulo(m: Maniobra): String = when (m) {
        Maniobra.IZQUIERDA -> "Gira a la izquierda"
        Maniobra.DERECHA -> "Gira a la derecha"
        Maniobra.IZQUIERDA_FUERTE -> "Gira completamente a la izquierda"
        Maniobra.DERECHA_FUERTE -> "Gira completamente a la derecha"
        Maniobra.ESCALERAS -> "Escaleras adelante"
        Maniobra.LLEGADA -> "Llegas a tu destino"
    }

    private fun accion(m: Maniobra): String = when (m) {
        Maniobra.ESCALERAS -> "toma las escaleras"
        Maniobra.LLEGADA -> "llegarás a tu destino"
        else -> titulo(m).replaceFirstChar { it.lowercase() }
    }

    /** "Avanza 40 metros y gira a la derecha"; si la maniobra ya está encima, solo "Gira a la derecha". */
    fun frase(s: Siguiente): String =
        if (s.distanciaM < 15) titulo(s.maniobra)
        else "Avanza ${VoiceCues.metros(s.distanciaM)} y ${accion(s.maniobra)}"

    /** Texto corto para la tarjeta: "40 m". */
    fun distanciaCorta(d: Double): String = if (d < 10) "Ahora" else "%.0f m".format(d)

    fun totalM(geom: List<GeoPoint>): Double = (0 until geom.size - 1).sumOf { RouteProgressCalc.distanceM(geom[it], geom[it + 1]) }

    /**
     * Metros desde el inicio de [geom] hasta el punto de la línea más cercano a [p], buscando desde [fromM]
     * en adelante (así una ruta que pasa dos veces cerca del mismo lugar no se confunde).
     */
    fun alongOf(p: GeoPoint, geom: List<GeoPoint>, fromM: Double = 0.0): Double {
        var acc = 0.0
        var best = Double.MAX_VALUE
        var bestAlong = fromM
        val kx = M_PER_DEG * cos(Math.toRadians(p.lat))
        for (i in 0 until geom.size - 1) {
            val a = geom[i]; val b = geom[i + 1]
            val len = RouteProgressCalc.distanceM(a, b)
            if (acc + len >= fromM) {
                val ax = (a.lon - p.lon) * kx; val ay = (a.lat - p.lat) * M_PER_DEG
                val dx = (b.lon - a.lon) * kx; val dy = (b.lat - a.lat) * M_PER_DEG
                val l2 = dx * dx + dy * dy
                var t = if (l2 < 1e-9) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
                if (acc + t * len < fromM && len > 0) t = ((fromM - acc) / len).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                if (d < best - 0.5) { best = d; bestAlong = acc + t * len }
            }
            acc += len
        }
        return bestAlong
    }

    /** Pasos de la ruta (en orden) a partir de los avisos de giro/escaleras, más la llegada al final. */
    fun plan(cues: List<VoiceCue>, geom: List<GeoPoint>): List<Paso> {
        if (geom.size < 2) return emptyList()
        val total = totalM(geom)
        val pasos = ArrayList<Paso>()
        var desde = 0.0
        for (c in cues) {
            val s = alongOf(c.point, geom, desde)
            if (s >= total - 1.0) continue
            pasos.add(Paso(s, c.maniobra))
            desde = s
        }
        pasos.add(Paso(total, Maniobra.LLEGADA))
        return pasos
    }

    /** Próxima maniobra para alguien que ya recorrió [userAlongM] metros de la ruta. */
    fun siguiente(pasos: List<Paso>, userAlongM: Double): Siguiente? {
        if (pasos.isEmpty()) return null
        val total = pasos.last().alongM
        val i = pasos.indexOfFirst { it.alongM > userAlongM + PASADA_M }.let { if (it < 0) pasos.size - 1 else it }
        val p = pasos[i]
        return Siguiente(p.maniobra, (p.alongM - userAlongM).coerceAtLeast(0.0), (total - userAlongM).coerceAtLeast(0.0), i)
    }

    private const val M_PER_DEG = 111_320.0
}

/**
 * Decide qué decir por voz mientras se navega:
 * - al pasar a un paso nuevo: "Avanza 60 metros y gira a la izquierda";
 * - al acercarse (≤ 15 m) a una maniobra anunciada desde lejos: "Gira a la izquierda".
 * No repite: cada frase se dice una vez.
 */
class GuidanceTracker(private val pasos: List<Paso>) {
    private var indice = -1
    private var avisoCerca = false

    fun update(userAlongM: Double): String? {
        val s = TurnByTurn.siguiente(pasos, userAlongM) ?: return null
        if (s.indice != indice) {
            indice = s.indice
            avisoCerca = s.distanciaM < 15 || s.maniobra == Maniobra.LLEGADA
            return TurnByTurn.frase(s)
        }
        if (!avisoCerca && s.distanciaM <= 15) {
            avisoCerca = true
            return TurnByTurn.titulo(s.maniobra)
        }
        return null
    }
}
