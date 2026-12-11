package ai.intentkey.ime

import ai.intentkey.R
import ai.intentkey.core.layout.KeyCode
import ai.intentkey.core.layout.KeyDef
import ai.intentkey.core.layout.KeyKind
import ai.intentkey.core.layout.KeyboardPage
import ai.intentkey.core.layout.PageKind
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.EditorInfo
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the keys and turns touches into key events.
 *
 * Character keys commit on release (or when another finger goes down, for fast two-thumb typing),
 * so a finger can slide to the intended key. Delete acts on press and repeats while held. Long press
 * opens alternates, switches to caps lock (shift), or opens the system keyboard picker (space and
 * globe). With TalkBack, keys are exposed as virtual views and type on lift.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onKey(code: KeyCode, text: String?)
        /** Returns true when the long press was handled and the key should not also be typed. */
        fun onKeyLongPress(code: KeyCode): Boolean
        fun onKeyFeedback(code: KeyCode)
        fun describeKey(key: KeyDef): String
    }

    var listener: Listener? = null

    var page: KeyboardPage? = null
        set(value) {
            field = value
            cancelAllPointers()
            requestLayout()
            relayout()
            accessibility.invalidateRoot()
            invalidate()
        }

    var palette: KeyboardPalette = KeyboardPalette.light(false)
        set(value) {
            field = value
            invalidate()
        }

    var shiftState: ShiftState = ShiftState.OFF
        set(value) {
            if (field == value) return
            field = value
            accessibility.invalidateRoot()
            invalidate()
        }

    /** EditorInfo action for the enter key icon; null shows a plain return key. */
    var enterAction: Int? = null
        set(value) {
            field = value
            invalidate()
        }

    var spaceLabel: String = ""
        set(value) {
            field = value
            invalidate()
        }

    var rowHeightPx: Int = dp(56f).toInt()
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private class LaidKey(val def: KeyDef, val rect: RectF, val cell: RectF, val row: Int)

    private class Pointer(
        val id: Int,
        var keyIndex: Int,
        var longPressed: Boolean = false,
        var popup: Popup? = null,
    )

    private class Popup(val keyIndex: Int, val options: List<String>, val cells: List<RectF>, var selected: Int)

    private var keys: List<LaidKey> = emptyList()
    private var rowCount = 0
    private val pointers = LinkedHashMap<Int, Pointer>()
    private var previewKey = -1
    private val handler = Handler(Looper.getMainLooper())
    private var longPressTask: Runnable? = null
    private var repeatTask: Runnable? = null
    private val accessibilityManager = context.getSystemService(AccessibilityManager::class.java)

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1f) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val tempRect = RectF()
    private val radius get() = dp(palette.cornerRadiusDp)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backgroundPaint = Paint()
    private var gradientKey: Pair<List<Int>, Int>? = null
    private val gapH = dp(3f)
    private val gapV = dp(5f)

    private val icons = HashMap<Int, Drawable>()

    private val accessibility = KeyAccessibility()

    init {
        ViewCompat.setAccessibilityDelegate(this, accessibility)
        isHapticFeedbackEnabled = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rows = page?.rows?.size ?: 4
        setMeasuredDimension(width, paddingTop + paddingBottom + rows * rowHeightPx)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = relayout()

    private fun relayout() {
        val page = page ?: return
        if (width == 0) return
        rowCount = page.rows.size
        val usable = width - paddingLeft - paddingRight
        val unit = usable / page.units
        val laid = ArrayList<LaidKey>()
        page.rows.forEachIndexed { rowIndex, row ->
            val rowWidth = row.sumOf { it.width.toDouble() }.toFloat()
            var x = paddingLeft + (page.units - rowWidth) / 2f * unit
            val top = (paddingTop + rowIndex * rowHeightPx).toFloat()
            row.forEachIndexed { index, def ->
                val w = def.width * unit
                val cellLeft = if (index == 0) paddingLeft.toFloat() else x
                val cellRight = if (index == row.lastIndex) (width - paddingRight).toFloat() else x + w
                laid += LaidKey(
                    def = def,
                    rect = RectF(x + gapH, top + gapV, x + w - gapH, top + rowHeightPx - gapV),
                    cell = RectF(cellLeft, top, cellRight, top + rowHeightPx),
                    row = rowIndex,
                )
                x += w
            }
        }
        keys = laid
        labelPaint.textSize = rowHeightPx * 0.42f
        hintPaint.textSize = rowHeightPx * 0.2f
    }

    // ---- Drawing ------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        // Fill only our bounds: parents do not clip, so drawColor would paint over the top bar.
        val gradient = palette.backgroundGradient
        if (gradient.size > 1) {
            if (gradientKey != gradient to height) {
                backgroundPaint.shader = android.graphics.LinearGradient(
                    0f, 0f, 0f, height.toFloat(), gradient.toIntArray(), null, android.graphics.Shader.TileMode.CLAMP,
                )
                gradientKey = gradient to height
            }
        } else {
            backgroundPaint.shader = null
            backgroundPaint.color = palette.background
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        val pressed = pointers.values.mapTo(HashSet()) { it.keyIndex }
        keys.forEachIndexed { index, key -> drawKey(canvas, key, index in pressed) }
        if (previewKey >= 0 && pointers.values.none { it.popup != null }) drawPreview(canvas, keys.getOrNull(previewKey))
        pointers.values.firstNotNullOfOrNull { it.popup }?.let { drawPopup(canvas, it) }
    }

    private fun drawKey(canvas: Canvas, key: LaidKey, pressed: Boolean) {
        val def = key.def
        val isFunction = def.kind == KeyKind.FUNCTION
        val isAccentEnter = def.kind == KeyKind.ENTER && enterAction != null
        keyPaint.color = when {
            isAccentEnter -> palette.accent
            isFunction && def.code == KeyCode.Shift && shiftState != ShiftState.OFF -> if (pressed) palette.keyPressed else palette.key
            isFunction || def.kind == KeyKind.ENTER -> if (pressed) palette.functionKeyPressed else palette.functionKey
            else -> if (pressed) palette.keyPressed else palette.key
        }
        if (palette.keyShadow > 0) {
            val offset = dp(palette.keyShadow.toFloat())
            shadowPaint.color = if (palette.keyShadow == 1) 0x40000000 else 0x66000000
            tempRect.set(key.rect.left, key.rect.top + offset, key.rect.right, key.rect.bottom + offset)
            canvas.drawRoundRect(tempRect, radius, radius, shadowPaint)
        }
        canvas.drawRoundRect(key.rect, radius, radius, keyPaint)
        if (palette.keyBorder != 0 && palette.borderWidthDp > 0f) {
            borderPaint.color = palette.keyBorder
            borderPaint.strokeWidth = dp(palette.borderWidthDp)
            canvas.drawRoundRect(key.rect, radius, radius, borderPaint)
        }
        val tint = if (isAccentEnter) palette.onAccent else palette.label
        val icon = iconFor(def)
        if (icon != null) {
            drawIcon(canvas, icon, key.rect, tint)
            return
        }
        val label = labelFor(def)
        labelPaint.color = tint
        labelPaint.typeface = labelTypeface()
        val baseSize = rowHeightPx * 0.42f
        labelPaint.textSize = when {
            def.kind == KeyKind.SPACE -> rowHeightPx * 0.24f
            label.codePointCount(0, label.length) > 2 -> rowHeightPx * 0.27f
            label.codePointCount(0, label.length) == 2 -> rowHeightPx * 0.34f
            else -> baseSize
        }
        if (def.kind == KeyKind.SPACE) labelPaint.color = palette.hint
        drawCentered(canvas, label, key.rect.centerX(), key.rect.centerY(), labelPaint)
        def.hint?.let {
            hintPaint.color = palette.hint
            canvas.drawText(it, key.rect.right - dp(4f), key.rect.top + hintPaint.textSize + dp(2f), hintPaint)
        }
    }

    private fun labelTypeface(): Typeface = when {
        palette.labelWeight >= 700 -> Typeface.DEFAULT_BOLD
        palette.labelWeight >= 500 -> mediumTypeface
        else -> Typeface.DEFAULT
    }

    private val mediumTypeface: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    private fun drawPreview(canvas: Canvas, key: LaidKey?) {
        key ?: return
        if (key.def.kind != KeyKind.CHARACTER || isTouchExploring()) return
        val width = max(key.rect.width() * 1.25f, dp(44f))
        val height = rowHeightPx * 1.1f
        tempRect.set(key.rect.centerX() - width / 2, key.rect.top - height - dp(4f), key.rect.centerX() + width / 2, key.rect.top - dp(4f))
        clampHorizontally(tempRect)
        keyPaint.color = palette.popup
        canvas.drawRoundRect(tempRect, radius, radius, keyPaint)
        borderPaint.color = palette.hint
        borderPaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(tempRect, radius, radius, borderPaint)
        labelPaint.color = palette.label
        labelPaint.textSize = rowHeightPx * 0.55f
        drawCentered(canvas, labelFor(key.def), tempRect.centerX(), tempRect.centerY(), labelPaint)
    }

    private fun drawPopup(canvas: Canvas, popup: Popup) {
        val first = popup.cells.first()
        val last = popup.cells.last()
        tempRect.set(first.left - dp(4f), first.top - dp(4f), last.right + dp(4f), last.bottom + dp(4f))
        keyPaint.color = palette.popup
        canvas.drawRoundRect(tempRect, radius, radius, keyPaint)
        borderPaint.color = palette.hint
        borderPaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(tempRect, radius, radius, borderPaint)
        popup.options.forEachIndexed { index, option ->
            val cell = popup.cells[index]
            if (index == popup.selected) {
                keyPaint.color = palette.popupSelected
                canvas.drawRoundRect(cell, radius, radius, keyPaint)
                labelPaint.color = palette.onAccent
            } else {
                labelPaint.color = palette.label
            }
            labelPaint.textSize = rowHeightPx * if (option.length > 2) 0.28f else 0.42f
            drawCentered(canvas, option, cell.centerX(), cell.centerY(), labelPaint)
        }
    }

    private fun drawCentered(canvas: Canvas, text: String, cx: Float, cy: Float, paint: Paint) {
        val baseline = cy - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(text, cx, baseline, paint)
    }

    private fun drawIcon(canvas: Canvas, icon: Drawable, rect: RectF, tint: Int) {
        val size = (min(rect.height(), rect.width()) * 0.5f).toInt()
        val left = (rect.centerX() - size / 2f).toInt()
        val top = (rect.centerY() - size / 2f).toInt()
        icon.setBounds(left, top, left + size, top + size)
        icon.setTint(tint)
        icon.draw(canvas)
    }

    private fun iconFor(def: KeyDef): Drawable? {
        val id = when (def.code) {
            KeyCode.Shift -> when (shiftState) {
                ShiftState.OFF -> R.drawable.ic_key_shift
                ShiftState.ONCE -> R.drawable.ic_key_shift_on
                ShiftState.LOCKED -> R.drawable.ic_key_caps
            }
            KeyCode.Delete -> R.drawable.ic_key_delete
            KeyCode.Language -> R.drawable.ic_key_globe
            KeyCode.Emoji -> R.drawable.ic_key_emoji
            KeyCode.Enter -> when (enterAction) {
                EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_key_search
                EditorInfo.IME_ACTION_SEND -> R.drawable.ic_key_send
                EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_key_next
                EditorInfo.IME_ACTION_PREVIOUS -> R.drawable.ic_key_previous
                EditorInfo.IME_ACTION_DONE -> R.drawable.ic_key_done
                else -> R.drawable.ic_key_enter
            }
            else -> return null
        }
        return icons.getOrPut(id) { ContextCompat.getDrawable(context, id)!!.mutate() }
    }

    private fun labelFor(def: KeyDef): String = when (def.code) {
        KeyCode.Space -> spaceLabel
        is KeyCode.Text -> displayText(def)
        else -> def.label
    }

    private fun displayText(def: KeyDef): String {
        val text = (def.code as KeyCode.Text).value
        val letters = page?.kind == PageKind.LETTERS
        if (!letters || shiftState == ShiftState.OFF || text == "ß") return text
        return if (text.length == 1 && text[0].isLetter()) text.uppercase() else text
    }

    private fun clampHorizontally(rect: RectF) {
        if (rect.left < 0) rect.offset(-rect.left, 0f)
        if (rect.right > width) rect.offset(width - rect.right, 0f)
    }

    // ---- Touch --------------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // Rollover: a new finger commits keys still held by other fingers.
                pointers.values.filter { !it.longPressed && it.popup == null }.forEach { commit(it) }
                pointers.entries.removeAll { !it.value.longPressed && it.value.popup == null }
                val index = event.actionIndex
                val keyIndex = keyAt(event.getX(index), event.getY(index))
                if (keyIndex < 0) return true
                val pointer = Pointer(event.getPointerId(index), keyIndex)
                pointers[pointer.id] = pointer
                onPress(pointer)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                val pointer = pointers[event.getPointerId(i)] ?: continue
                val popup = pointer.popup
                if (popup != null) {
                    val x = event.getX(i)
                    val selected = popup.cells.indexOfFirst { x >= it.left && x <= it.right }
                    val clamped = if (selected >= 0) selected else if (x < popup.cells.first().left) 0 else popup.cells.lastIndex
                    if (clamped != popup.selected) {
                        popup.selected = clamped
                        invalidate()
                    }
                    continue
                }
                if (pointer.longPressed) continue
                val keyIndex = keyAt(event.getX(i), event.getY(i))
                val current = keys.getOrNull(pointer.keyIndex)?.def?.code
                if (keyIndex >= 0 && keyIndex != pointer.keyIndex && current != KeyCode.Delete && current != KeyCode.Shift) {
                    pointer.keyIndex = keyIndex
                    scheduleLongPress(pointer)
                    previewKey = keyIndex
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val pointer = pointers.remove(event.getPointerId(index)) ?: return true
                val x = event.getX(index)
                val y = event.getY(index)
                if (pointer.popup == null && (x < 0 || y < 0 || x > width || y > height)) {
                    // Sliding off the keyboard cancels the key instead of typing it.
                    cancelTimers()
                    if (pointers.isEmpty()) previewKey = -1
                    invalidate()
                    return true
                }
                finish(pointer)
            }
            MotionEvent.ACTION_CANCEL -> cancelAllPointers()
        }
        return true
    }

    private fun onPress(pointer: Pointer) {
        val key = keys[pointer.keyIndex].def
        listener?.onKeyFeedback(key.code)
        when (key.code) {
            KeyCode.Delete -> {
                listener?.onKey(KeyCode.Delete, null)
                scheduleRepeat()
            }
            KeyCode.Shift -> {
                listener?.onKey(KeyCode.Shift, null)
                scheduleLongPress(pointer)
            }
            else -> scheduleLongPress(pointer)
        }
        previewKey = pointer.keyIndex
        invalidate()
    }

    private fun finish(pointer: Pointer) {
        cancelTimers()
        val popup = pointer.popup
        when {
            popup != null -> {
                val choice = popup.options.getOrNull(popup.selected)
                if (choice != null) listener?.onKey(KeyCode.Text(choice), choice)
            }
            !pointer.longPressed -> commit(pointer)
        }
        if (pointers.isEmpty()) previewKey = -1
        invalidate()
    }

    private fun commit(pointer: Pointer) {
        val key = keys.getOrNull(pointer.keyIndex)?.def ?: return
        when (val code = key.code) {
            KeyCode.Delete, KeyCode.Shift -> Unit // Handled on press.
            // The raw value: the input controller applies shift so casing has one owner.
            is KeyCode.Text -> listener?.onKey(code, code.value)
            else -> listener?.onKey(code, null)
        }
    }

    private fun scheduleLongPress(pointer: Pointer) {
        longPressTask?.let(handler::removeCallbacks)
        val key = keys.getOrNull(pointer.keyIndex)?.def ?: return
        val wantsLongPress = key.alternates.isNotEmpty() ||
            key.code == KeyCode.Space || key.code == KeyCode.Language || key.code == KeyCode.Shift
        if (!wantsLongPress) return
        val task = Runnable {
            if (pointers[pointer.id] !== pointer || pointer.longPressed) return@Runnable
            pointer.longPressed = true
            if (key.alternates.isNotEmpty()) {
                pointer.popup = buildPopup(pointer.keyIndex)
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            } else if (listener?.onKeyLongPress(key.code) != true) {
                pointer.longPressed = false
            }
            invalidate()
        }
        longPressTask = task
        handler.postDelayed(task, LONG_PRESS_MS)
    }

    private fun scheduleRepeat() {
        repeatTask?.let(handler::removeCallbacks)
        val task = object : Runnable {
            override fun run() {
                if (pointers.values.none { keys.getOrNull(it.keyIndex)?.def?.code == KeyCode.Delete }) return
                listener?.onKey(KeyCode.Delete, null)
                handler.postDelayed(this, REPEAT_INTERVAL_MS)
            }
        }
        repeatTask = task
        handler.postDelayed(task, REPEAT_DELAY_MS)
    }

    private fun cancelTimers() {
        longPressTask?.let(handler::removeCallbacks)
        repeatTask?.let(handler::removeCallbacks)
        longPressTask = null
        repeatTask = null
    }

    private fun cancelAllPointers() {
        cancelTimers()
        pointers.clear()
        previewKey = -1
        invalidate()
    }

    private fun buildPopup(keyIndex: Int): Popup {
        val key = keys[keyIndex]
        val options = key.def.alternates.map { alt ->
            if (shiftState != ShiftState.OFF && page?.kind == PageKind.LETTERS && alt.length == 1 && alt[0].isLetter() && alt != "ß") alt.uppercase() else alt
        }
        val cellWidth = max(key.rect.width(), dp(38f))
        val cellHeight = rowHeightPx * 0.9f
        val total = cellWidth * options.size
        var left = key.rect.centerX() - cellWidth / 2f
        if (left + total > width - dp(4f)) left = width - dp(4f) - total
        if (left < dp(4f)) left = dp(4f)
        val top = key.rect.top - cellHeight - dp(8f)
        val cells = options.indices.map { i -> RectF(left + i * cellWidth, top, left + (i + 1) * cellWidth, top + cellHeight) }
        return Popup(keyIndex, options, cells, selected = 0)
    }

    private fun keyAt(x: Float, y: Float): Int {
        if (keys.isEmpty()) return -1
        val row = ((y - paddingTop) / rowHeightPx).toInt().coerceIn(0, rowCount - 1)
        var best = -1
        var bestDistance = Float.MAX_VALUE
        keys.forEachIndexed { index, key ->
            if (key.row != row) return@forEachIndexed
            if (x >= key.cell.left && x < key.cell.right) return index
            val distance = min(abs(x - key.cell.left), abs(x - key.cell.right))
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAllPointers()
    }

    // ---- Accessibility ------------------------------------------------------------------------

    private fun isTouchExploring() = accessibilityManager?.isTouchExplorationEnabled == true

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT && isTouchExploring()) {
            // Lift to type: releasing a finger over a key types it.
            val index = keyAt(event.x, event.y)
            if (index >= 0 && event.y >= 0 && event.y <= height) {
                accessibility.activate(index)
            }
        }
        return accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)
    }

    private inner class KeyAccessibility : ExploreByTouchHelper(this) {

        fun activate(index: Int) {
            val key = keys.getOrNull(index)?.def ?: return
            listener?.onKeyFeedback(key.code)
            when (val code = key.code) {
                is KeyCode.Text -> listener?.onKey(code, code.value)
                else -> listener?.onKey(code, null)
            }
            invalidateVirtualView(index)
        }

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (y < 0 || y > height) return INVALID_ID
            return keyAt(x, y).takeIf { it >= 0 } ?: INVALID_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            keys.indices.forEach(virtualViewIds::add)
        }

        override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
            val key = keys.getOrNull(virtualViewId)
            if (key == null) {
                node.contentDescription = ""
                node.setBoundsInParent(android.graphics.Rect(0, 0, 1, 1))
                return
            }
            val description = listener?.describeKey(key.def) ?: key.def.label
            node.contentDescription = if (key.def.kind == KeyKind.CHARACTER) {
                val shown = displayText(key.def)
                if (key.def.alternates.isNotEmpty()) context.getString(R.string.key_has_alternates, shown) else shown
            } else {
                description
            }
            node.className = "android.widget.Button"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            if (key.def.alternates.isNotEmpty() || key.def.code == KeyCode.Space || key.def.code == KeyCode.Language) {
                node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            }
            val bounds = android.graphics.Rect()
            key.rect.roundOut(bounds)
            node.setBoundsInParent(bounds)
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            val key = keys.getOrNull(virtualViewId)?.def ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    activate(virtualViewId)
                    true
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    val alternate = key.alternates.firstOrNull()
                    if (alternate != null) listener?.onKey(KeyCode.Text(alternate), alternate)
                    else listener?.onKeyLongPress(key.code)
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Float) = value * resources.displayMetrics.density

    companion object {
        private const val LONG_PRESS_MS = 380L
        private const val REPEAT_DELAY_MS = 400L
        private const val REPEAT_INTERVAL_MS = 55L
    }
}
