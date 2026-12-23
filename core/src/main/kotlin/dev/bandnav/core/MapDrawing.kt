package dev.bandnav.core

/** Turns the route and its surroundings into pictures. Order and widths are those of watchface/tools/route.py. */
public object MapDrawing {
    private val HIDDEN = setOf("service", "proposed", "construction")
    private val PATHS = setOf("path", "footway", "steps", "bridleway", "cycleway")
    private val MAIN = setOf("motorway", "trunk", "primary", "secondary", "tertiary")
    private const val START = 0xFF22C55E.toInt()

    /** The large map that is cut into tiles. */
    public fun map(route: RouteModel, near: Near, scheme: Scheme, layers: Layers): Drawing {
        val grid = route.tiles
        val out = Canvas(route, scheme, grid.left, grid.top, TileGrid.MPP, grid.cols * TileGrid.TILE, grid.rows * TileGrid.TILE)
        if (layers.forest) out.forests(near)
        if (layers.buildings) out.buildings(near)
        if (layers.streams) for (w in near.water) out.line(route.ground.pos(w.line), scheme.water)
        val roads = near.ways.mapNotNull { w -> look(w.highway, scheme)?.let { route.ground.pos(w.line) to it } }
        for ((line, look) in roads) look.casing?.let { out.line(line, it, look.width + 2.5f) }
        for ((line, look) in roads) out.line(line, look)
        if (layers.otherTrails) out.otherTrails(near, 4.5f)
        out.line(route.path.points, scheme.edge, scheme.edgeWidth)
        out.route(13f, 9.5f, whiteEdge = true)
        for (end in listOf(0.0, route.path.total)) out.dot(route.path.at(end), 8f, scheme.edge, 4.5f, scheme.dot)
        return out.drawing()
    }

    /** The whole route in one picture. Buildings would only be dust in it. */
    public fun overview(route: RouteModel, near: Near, scheme: Scheme, layers: Layers): Drawing {
        val view = route.overview
        val out = Canvas(route, scheme, view.left, view.top, view.mpp, Overview.W, Overview.H)
        if (layers.forest) out.forests(near)
        if (layers.streams) for (w in near.water) out.line(route.ground.pos(w.line), scheme.water.colour, 1.2f)
        // At this width there is no room for a casing: a white road on a pale map has to take the colour of its edge.
        val road = scheme.road.run { if (scheme.base == Base.LIGHT) casing ?: colour else colour }
        for (w in near.ways) if (w.highway in MAIN) out.line(route.ground.pos(w.line), road, 2f)
        if (layers.otherTrails) out.otherTrails(near, 1.8f)
        out.route(9f, 5.5f, whiteEdge = false)
        for (p in route.points) out.dot(route.path.at(p.at.toDouble()), 5f, scheme.edge, 3f, scheme.dot)
        out.dot(route.path.points.first(), 8f, scheme.dot, 5f, START)
        out.flag(route.path.points.last(), scheme.theme.text)
        return out.drawing()
    }

    /** The whole route with the paths around it, in any shape: the large picture in the app. unit is the size of a thin line. */
    public fun poster(route: RouteModel, near: Near, scheme: Scheme, layers: Layers, width: Int, height: Int, unit: Float): Drawing {
        val points = route.path.points
        val west = points.minOf { it.x }
        val east = points.maxOf { it.x }
        val south = points.minOf { it.y }
        val north = points.maxOf { it.y }
        val room = 26 * unit
        val mpp = maxOf((east - west) / (width - 2 * room), (north - south) / (height - 2 * room), 1.0)
        val out = Canvas(route, scheme, (west + east) / 2 - mpp * width / 2, (north + south) / 2 + mpp * height / 2, mpp, width, height)
        if (layers.forest) out.forests(near)
        if (layers.streams) for (w in near.water) out.line(route.ground.pos(w.line), scheme.water.colour, unit)
        for (w in near.ways) look(w.highway, scheme)?.let { look ->
            val colour = if (scheme.base == Base.LIGHT) look.casing ?: look.colour else look.colour
            out.line(route.ground.pos(w.line), colour, if (w.highway in MAIN) 2 * unit else unit)
        }
        out.route(5.5f * unit, 3.5f * unit, whiteEdge = false)
        for (end in listOf(points.first(), points.last())) out.dot(end, 5 * unit, scheme.edge, 3 * unit, scheme.dot)
        return out.drawing()
    }

    /** The overview as the band shows it in its list of watchfaces. */
    public fun preview(overview: Drawing): Drawing {
        val scale = FacePacker.PREVIEW_W / Overview.W.toFloat()
        return overview.placed(FacePacker.PREVIEW_W, FacePacker.PREVIEW_H, scale, 0f, 44 * scale)
    }

    private fun look(highway: String?, scheme: Scheme): Stroke? = when (highway) {
        null, in HIDDEN -> null
        in PATHS -> scheme.path
        "track" -> scheme.track
        in MAIN -> scheme.mainRoad
        else -> scheme.road
    }

    private class Canvas(
        val route: RouteModel, val scheme: Scheme,
        val left: Double, val top: Double, val mpp: Double, val width: Int, val height: Int,
    ) {
        private val shapes = ArrayList<Shape>()

        fun drawing() = Drawing(width, height, scheme.background, shapes)

        fun line(points: List<Pos>, look: Stroke) = line(points, look.colour, look.width)
        fun line(points: List<Pos>, colour: Int, width: Float) = add(Shape.Line(pixels(points), colour, width * scheme.thickness))

        fun forests(near: Near) {
            for (f in near.forests) add(Shape.Polygon(f.rings.map { pixels(route.ground.pos(it)) }, scheme.forest))
        }

        fun buildings(near: Near) {
            for (b in near.buildings) add(Shape.Polygon(b.rings.map { pixels(route.ground.pos(it)) }, scheme.building))
        }

        fun otherTrails(near: Near, width: Float) {
            for (w in near.ways) w.trails.minOrNull()?.let { line(route.ground.pos(w.line), scheme.trails.getValue(it), width) }
        }

        fun route(edgeWidth: Float, width: Float, whiteEdge: Boolean) {
            for (s in route.sections) {
                val part = route.path.between(s.from.toDouble(), s.to.toDouble())
                val special = scheme.blackEdge.takeIf { whiteEdge && s.trail == Trail.BLACK }
                line(part, special ?: scheme.edge, edgeWidth)
                line(part, scheme.trails.getValue(s.trail), if (special == null) width else width - 1)
            }
        }

        fun dot(at: Pos, edgeRadius: Float, edge: Int, radius: Float, colour: Int) {
            add(Shape.Circle(x(at), y(at), edgeRadius, edge))
            add(Shape.Circle(x(at), y(at), radius, colour))
        }

        fun flag(at: Pos, colour: Int) {
            val x = x(at)
            val y = y(at)
            val cloth = floatArrayOf(x, y - 22, x + 15, y - 16, x, y - 10)
            add(Shape.Polygon(listOf(cloth), colour))
            add(Shape.Line(floatArrayOf(x, y) + cloth, colour, 2.5f))
        }

        private fun add(shape: Shape) { if (shape.touches(0, 0, width, height)) shapes += shape }
        private fun x(p: Pos) = ((p.x - left) / mpp).toFloat()
        private fun y(p: Pos) = ((top - p.y) / mpp).toFloat()
        private fun pixels(points: List<Pos>) = FloatArray(points.size * 2) { if (it % 2 == 0) x(points[it / 2]) else y(points[it / 2]) }
    }
}
