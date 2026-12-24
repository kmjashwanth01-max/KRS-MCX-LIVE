package com.example.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.model.PricePoint
import com.example.model.PriceTickDirection
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Renders high-DPI area-line curve Bitmaps for Home Screen Live Graph Widgets
 * (Gold 999 10g & Silver 1kg 1-second streams).
 */
object WidgetGraphBitmapRenderer {

    private class RenderScratch {
        val bgRect = RectF()
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(182, 11, 16, 26)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(92, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        val topHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E2736")
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
        }
        val prevPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val innerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val coreDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val linePath = Path()
        val fillPath = Path()
        var xs = FloatArray(120)
        var ys = FloatArray(120)
        var cachedGradIsUp: Boolean? = null
        var cachedGradTop: Float = -1f
        var cachedGradBottom: Float = -1f
        var cachedGradShader: LinearGradient? = null

        fun ensureCapacity(n: Int) {
            if (xs.size < n) {
                xs = FloatArray(n)
                ys = FloatArray(n)
            }
        }
    }

    private val threadScratch = ThreadLocal<RenderScratch>()

    private fun getScratch(): RenderScratch {
        return threadScratch.get() ?: RenderScratch().also { threadScratch.set(it) }
    }

    fun renderGraphBitmap(
        points: List<PricePoint>,
        currentPrice: Double,
        prevClose: Double,
        openPrice: Double,
        direction: PriceTickDirection,
        widthPx: Int = 480,
        heightPx: Int = 165,
        frameBorderColor: Int? = null
    ): Bitmap {
        val safeW = widthPx.coerceIn(240, 1400)
        val safeH = heightPx.coerceIn(100, 700)
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val s = getScratch()

        val resolvedDir = WidgetPriceTracker.resolveDisplayDirection(
            tickDir = direction,
            currentPrice = currentPrice,
            previousClosePrice = prevClose,
            openPrice = openPrice
        )
        val isUp = resolvedDir != PriceTickDirection.DOWN
        val lineColor = if (isUp) Color.parseColor("#00E676") else Color.parseColor("#FF5252")
        val glowColor = if (isUp) Color.argb(95, 0, 230, 118) else Color.argb(95, 255, 82, 82)
        val gradTopColor = if (isUp) Color.argb(110, 0, 230, 118) else Color.argb(110, 255, 82, 82)
        val gradBottomColor = if (isUp) Color.argb(8, 0, 230, 118) else Color.argb(8, 255, 82, 82)

        // Clean KRS Terminal plot container
        s.bgRect.set(1f, 1f, safeW - 1f, safeH - 1f)
        canvas.drawRoundRect(s.bgRect, 22f, 22f, s.bgPaint)
        s.borderPaint.color = frameBorderColor ?: Color.argb(92, 255, 255, 255)
        canvas.drawRoundRect(s.bgRect, 22f, 22f, s.borderPaint)
        canvas.drawLine(24f, 2.5f, safeW - 24f, 2.5f, s.topHighlightPaint)

        // Normalize series (>= 2 points always)
        val referenceLinePrice = when {
            openPrice > 0.0 && openPrice.isFinite() -> openPrice
            prevClose > 0.0 && prevClose.isFinite() -> prevClose
            else -> 0.0
        }
        val effectivePoints = buildEffectiveSeries(points, currentPrice, prevClose, openPrice)
        var minPrice = Double.MAX_VALUE
        var maxPrice = Double.MIN_VALUE
        for (p in effectivePoints) {
            if (p.price > 0.0 && p.price.isFinite()) {
                minPrice = min(minPrice, p.price)
                maxPrice = max(maxPrice, p.price)
            }
        }
        if (referenceLinePrice > 0.0) {
            minPrice = min(minPrice, referenceLinePrice)
            maxPrice = max(maxPrice, referenceLinePrice)
        }
        if (minPrice == Double.MAX_VALUE || maxPrice == Double.MIN_VALUE) {
            minPrice = max(1.0, currentPrice)
            maxPrice = minPrice + 10.0
        }

        val rawSpan = maxPrice - minPrice
        val minVisualPad = max(1.0, maxPrice * 0.00035)
        val paddedMin = minPrice - max(rawSpan * 0.14, minVisualPad)
        val paddedMax = maxPrice + max(rawSpan * 0.14, minVisualPad)
        val priceRange = max(1e-4, paddedMax - paddedMin)

        s.axisLabelPaint.textSize = (safeH * 0.098f).coerceIn(18f, 26f)

        val highLabel = "₹${String.format(Locale.US, "%,.0f", maxPrice)}"
        val midVal = (maxPrice + minPrice) / 2.0
        val midLabel = "₹${String.format(Locale.US, "%,.0f", midVal)}"
        val lowLabel = "₹${String.format(Locale.US, "%,.0f", minPrice)}"

        val labelReserveW = max(s.axisLabelPaint.measureText(highLabel), s.axisLabelPaint.measureText(lowLabel)) + 20f
        val plotLeft = 18f
        val plotRight = (safeW - labelReserveW).coerceAtLeast(plotLeft + 100f)
        val plotTop = 20f
        val plotBottom = (safeH - 18f).coerceAtLeast(plotTop + 48f)
        val plotW = plotRight - plotLeft
        val plotH = plotBottom - plotTop

        fun yForPrice(p: Double): Float {
            val norm = ((p - paddedMin) / priceRange).toFloat().coerceIn(0f, 1f)
            return plotBottom - (norm * plotH)
        }

        // Subtle dashed horizontal gridlines
        for (i in 0..2) {
            val y = plotTop + (plotH * i / 2f)
            canvas.drawLine(plotLeft, y, plotRight, y, s.gridPaint)
        }

        // Y-axis labels aligned cleanly inside right gutter
        val rightEdgeX = safeW - 12f
        val textMetricsOffset = s.axisLabelPaint.textSize * 0.34f
        canvas.drawText(highLabel, rightEdgeX, plotTop + textMetricsOffset + 2f, s.axisLabelPaint)
        canvas.drawText(midLabel, rightEdgeX, plotTop + plotH / 2f + textMetricsOffset, s.axisLabelPaint)
        canvas.drawText(lowLabel, rightEdgeX, plotBottom + textMetricsOffset - 4f, s.axisLabelPaint)

        // Market Open dashed reference baseline
        if (referenceLinePrice > 0.0) {
            val openY = yForPrice(referenceLinePrice)
            canvas.drawLine(plotLeft, openY, plotRight, openY, s.prevPaint)
        }

        // Build smooth line & filled area paths
        val linePath = s.linePath.apply { reset() }
        val fillPath = s.fillPath.apply { reset() }
        val n = effectivePoints.size
        s.ensureCapacity(n)
        val xs = s.xs
        val ys = s.ys
        for (i in 0 until n) {
            val frac = if (n > 1) i.toFloat() / (n - 1).toFloat() else 1f
            xs[i] = plotLeft + frac * plotW
            ys[i] = yForPrice(effectivePoints[i].price)
        }

        linePath.moveTo(xs[0], ys[0])
        fillPath.moveTo(xs[0], plotBottom)
        fillPath.lineTo(xs[0], ys[0])

        for (i in 1 until n) {
            val midX = (xs[i - 1] + xs[i]) * 0.5f
            linePath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i])
            fillPath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i])
        }
        fillPath.lineTo(xs[n - 1], plotBottom)
        fillPath.close()

        val shader = if (
            s.cachedGradShader != null &&
            s.cachedGradIsUp == isUp &&
            s.cachedGradTop == plotTop &&
            s.cachedGradBottom == plotBottom
        ) {
            s.cachedGradShader!!
        } else {
            LinearGradient(
                0f,
                plotTop,
                0f,
                plotBottom,
                gradTopColor,
                gradBottomColor,
                Shader.TileMode.CLAMP
            ).also {
                s.cachedGradShader = it
                s.cachedGradIsUp = isUp
                s.cachedGradTop = plotTop
                s.cachedGradBottom = plotBottom
            }
        }
        s.fillPaint.shader = shader
        canvas.drawPath(fillPath, s.fillPaint)

        s.linePaint.color = lineColor
        canvas.drawPath(linePath, s.linePaint)

        // Glowing endpoint dot
        val lastX = xs[n - 1]
        val lastY = ys[n - 1]
        s.outerGlowPaint.color = glowColor
        s.innerDotPaint.color = lineColor
        canvas.drawCircle(lastX, lastY, 11f, s.outerGlowPaint)
        canvas.drawCircle(lastX, lastY, 6.2f, s.innerDotPaint)
        canvas.drawCircle(lastX, lastY, 2.5f, s.coreDotPaint)

        return bitmap
    }

    internal fun buildEffectiveSeries(
        points: List<PricePoint>,
        currentPrice: Double,
        prevClose: Double,
        openPrice: Double
    ): List<PricePoint> {
        val hasValidCurrent = currentPrice > 0.0 && currentPrice.isFinite()
        val tailStart = (points.size - 90).coerceAtLeast(0)
        val valid = ArrayList<PricePoint>(min(points.size - tailStart, 90) + 1)
        for (i in tailStart until points.size) {
            val pt = points[i]
            if (pt.price > 0.0 && pt.price.isFinite()) {
                valid.add(pt)
            }
        }
        if (hasValidCurrent) {
            val last = valid.lastOrNull()
            if (last == null || kotlin.math.abs(last.price - currentPrice) > 0.01) {
                valid.add(PricePoint(System.currentTimeMillis(), currentPrice))
            }
        }
        if (valid.size >= 2) {
            return if (valid.size > 90) valid.subList(valid.size - 90, valid.size) else valid
        }
        val now = System.currentTimeMillis()
        val endVal = when {
            currentPrice > 0.0 && currentPrice.isFinite() -> currentPrice
            valid.isNotEmpty() -> valid.last().price
            else -> 100000.0
        }
        val startVal = when {
            openPrice > 0.0 && openPrice.isFinite() -> openPrice
            prevClose > 0.0 && prevClose.isFinite() -> prevClose
            valid.isNotEmpty() -> valid.first().price
            else -> endVal
        }
        return listOf(
            PricePoint(now - 2000L, startVal),
            PricePoint(now - 1000L, (startVal + endVal) * 0.5),
            PricePoint(now, endVal)
        )
    }
}
