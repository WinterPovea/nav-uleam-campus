package ec.edu.uleam.navigator.ui.voice

import ec.edu.uleam.navigator.routing.astar.GraphNode
import ec.edu.uleam.navigator.routing.astar.NodeType
import ec.edu.uleam.navigator.ui.map.GeoPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TurnByTurnTest {
    private val m = 1.0 / 111_320.0
    // 1 -> 2: 50 m al norte; 2 -> 3 -> 4: 100 m al este (giro a la derecha en 2)
    private val nodos = mapOf(
        1 to GraphNode(1, 0.0, 0.0, NodeType.CONEXION),
        2 to GraphNode(2, 50 * m, 0.0, NodeType.CONEXION),
        3 to GraphNode(3, 50 * m, 50 * m, NodeType.CONEXION),
        4 to GraphNode(4, 50 * m, 100 * m, NodeType.DESTINO)
    )
    private val geom = listOf(1, 2, 3, 4).map { GeoPoint(nodos[it]!!.latitude, nodos[it]!!.longitude) }
    private val pasos = TurnByTurn.plan(VoiceCues.plan(listOf(1, 2, 3, 4), nodos::get) { _, _ -> false }, geom)

    @Test
    fun pasosGiroYLlegada() {
        assertEquals(listOf(Maniobra.DERECHA, Maniobra.LLEGADA), pasos.map { it.maniobra })
        assertEquals(50.0, pasos[0].alongM, 0.5)
        assertEquals(150.0, pasos[1].alongM, 0.5)
        val s = TurnByTurn.siguiente(pasos, 10.0)!!
        assertEquals(Maniobra.DERECHA, s.maniobra)
        assertEquals(40.0, s.distanciaM, 0.5)
        assertEquals(140.0, s.restanteM, 0.5)
    }

    @Test
    fun vozDiceCuantoAvanzarYHaciaDonde() {
        val g = GuidanceTracker(pasos)
        assertEquals("Avanza 50 metros y gira a la derecha", g.update(0.0))
        assertNull(g.update(10.0))
        assertEquals("Gira a la derecha", g.update(36.0))        // a 14 m del giro
        assertNull(g.update(40.0))
        assertEquals("Avanza 100 metros y llegarás a tu destino", g.update(52.0))
        assertNull(g.update(120.0))
    }
}
