package com.example

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/**
 * Zero-permission universal "Open with" and "Share" chooser built solely with
 * core Android SDK widgets and Android's system default dark dialog theme.
 */
class UniversalChooserActivity : Activity() {

  private var dialog: AlertDialog? = null
  private var targetUri: Uri? = null
  private var rawMimeType: String? = null
  private var inferredMimeType: String? = null
  private var displayName: String = ""

  private var selectedCategory: MimeCategory = MimeCategory.ALL
  private var searchQuery: String = ""
  private val categoryCache = HashMap<MimeCategory, List<AppTarget>>()
  private val iconCache = HashMap<String, Drawable?>()

  private val pillViews = LinkedHashMap<MimeCategory, TextView>()
  private lateinit var themedContext: Context
  private lateinit var subtitleView: TextView
  private lateinit var emptyView: TextView
  private lateinit var listView: ListView
  private lateinit var adapter: AppListAdapter

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    themedContext = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    val uri = ChooserLogic.extractSharedUri(intent)
    if (uri == null) {
      showMissingUriDialog()
      return
    }

    targetUri = uri
    displayName = ChooserLogic.queryDisplayName(this, uri) ?: getString(R.string.chooser_unknown_file)
    rawMimeType = ChooserLogic.resolveRawMimeType(this, intent, uri)
    inferredMimeType = ChooserLogic.inferMimeType(displayName, rawMimeType)

    showChooserDialog()
  }

  override fun onDestroy() {
    dialog?.dismiss()
    dialog = null
    super.onDestroy()
  }

  private fun showMissingUriDialog() {
    dialog =
      AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle(R.string.chooser_error_no_uri_title)
        .setMessage(R.string.chooser_error_no_uri_message)
        .setPositiveButton(R.string.error_dialog_close) { _, _ -> finish() }
        .setOnCancelListener { finish() }
        .show()
  }

  private fun showChooserDialog() {
    val root = buildContentView()
    refreshTargets()

    dialog =
      AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setView(root)
        .setNegativeButton(R.string.chooser_cancel) { _, _ -> finish() }
        .setOnCancelListener { finish() }
        .show()
  }

  private fun buildContentView(): View {
    val primaryTextColor = resolveAttrColor(android.R.attr.textColorPrimary, Color.WHITE)
    val secondaryTextColor = resolveAttrColor(android.R.attr.textColorSecondary, COLOR_SECONDARY_TEXT)

    val container =
      LinearLayout(themedContext).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(8))
      }

    val titleView =
      TextView(themedContext).apply {
        text = displayName
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(primaryTextColor)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
      }
    container.addView(
      titleView,
      LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ),
    )

    subtitleView =
      TextView(themedContext).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(secondaryTextColor)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, dp(12))
      }
    container.addView(
      subtitleView,
      LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ),
    )

    val pillScroll =
      HorizontalScrollView(themedContext).apply {
        isHorizontalScrollBarEnabled = false
        setPadding(0, 0, 0, dp(8))
      }
    val pillRow =
      LinearLayout(themedContext).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
      }
    for (category in MimeCategory.entries) {
      val pill = buildCategoryPill(category)
      pillViews[category] = pill
      pillRow.addView(
        pill,
        LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = dp(6) },
      )
    }
    pillScroll.addView(pillRow)
    container.addView(
      pillScroll,
      LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ),
    )

    val searchInput =
      EditText(themedContext).apply {
        hint = getString(R.string.chooser_search_hint)
        setTextColor(primaryTextColor)
        setHintTextColor(secondaryTextColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        isSingleLine = true
        minimumHeight = dp(48)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = roundedRect(COLOR_SEARCH_BG, COLOR_PILL_STROKE, dp(10), dp(1))
        contentDescription = getString(R.string.chooser_search_hint)
        addTextChangedListener(
          object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
              searchQuery = s?.toString().orEmpty()
              refreshTargets()
            }
          }
        )
      }
    container.addView(
      searchInput,
      LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ).apply { bottomMargin = dp(8) },
    )

    val listFrame = MaxHeightFrameLayout(themedContext)
    adapter = AppListAdapter(primaryTextColor, secondaryTextColor)
    listView =
      ListView(themedContext).apply {
        this.adapter = this@UniversalChooserActivity.adapter
        dividerHeight = 0
        clipToPadding = false
        setOnItemClickListener { _, _, position, _ ->
          val target = this@UniversalChooserActivity.adapter.getItem(position)
          launchTarget(target)
        }
      }
    emptyView =
      TextView(themedContext).apply {
        text = getString(R.string.chooser_empty)
        setTextColor(secondaryTextColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(24), dp(16), dp(24))
        visibility = View.GONE
      }

    listFrame.addView(
      listView,
      FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ),
    )
    listFrame.addView(
      emptyView,
      FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ),
    )
    container.addView(
      listFrame,
      LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
      ),
    )

    updatePillStyles()
    return container
  }

  private fun buildCategoryPill(category: MimeCategory): TextView {
    return TextView(themedContext).apply {
      text = getString(category.labelRes)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
      gravity = Gravity.CENTER
      minimumHeight = dp(48)
      minimumWidth = dp(48)
      setPadding(dp(14), dp(8), dp(14), dp(8))
      isClickable = true
      isFocusable = true
      contentDescription = getString(category.labelRes)
      setOnClickListener {
        if (selectedCategory != category) {
          selectedCategory = category
          updatePillStyles()
          refreshTargets()
        }
      }
    }
  }

  private fun updatePillStyles() {
    val activeBg = roundedRect(COLOR_ACCENT, COLOR_ACCENT, dp(24), 0)
    val inactiveBg = roundedRect(Color.TRANSPARENT, COLOR_PILL_STROKE, dp(24), dp(1))
    val secondaryColor = resolveAttrColor(android.R.attr.textColorSecondary, COLOR_SECONDARY_TEXT)

    for ((category, pill) in pillViews) {
      val active = category == selectedCategory
      pill.background = if (active) activeBg else inactiveBg
      pill.setTextColor(if (active) Color.WHITE else secondaryColor)
      pill.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
      pill.isSelected = active
    }
  }

  private fun refreshTargets() {
    val uri = targetUri ?: return
    val baseTargets =
      categoryCache.getOrPut(selectedCategory) {
        ChooserLogic.queryTargetApps(
          context = this,
          uri = uri,
          rawMimeType = rawMimeType,
          inferredMimeType = inferredMimeType,
          category = selectedCategory,
        )
      }
    val filtered = ChooserLogic.filterTargets(baseTargets, searchQuery)
    adapter.submitList(filtered)

    val countLabel =
      if (filtered.size == 1) {
        getString(R.string.chooser_count_single)
      } else {
        getString(R.string.chooser_count_many, filtered.size)
      }
    val mimeLabel = rawMimeType ?: inferredMimeType ?: getString(R.string.chooser_unknown_mime)
    subtitleView.text = getString(R.string.chooser_subtitle_format, mimeLabel, countLabel)

    val hasItems = filtered.isNotEmpty()
    listView.visibility = if (hasItems) View.VISIBLE else View.GONE
    emptyView.visibility = if (hasItems) View.GONE else View.VISIBLE
  }

  private fun launchTarget(target: AppTarget) {
    val uri = targetUri ?: return
    try {
      startActivity(ChooserLogic.buildLaunchIntent(target, uri))
      finish()
    } catch (_: ActivityNotFoundException) {
      showLaunchError(target.label)
    } catch (_: SecurityException) {
      showLaunchError(target.label)
    }
  }

  private fun showLaunchError(appLabel: String) {
    Toast.makeText(
      this,
      getString(R.string.chooser_error_launch_failed, appLabel),
      Toast.LENGTH_SHORT,
    ).show()
  }

  private fun resolveAttrColor(attr: Int, fallback: Int): Int {
    val tv = TypedValue()
    return if (themedContext.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
  }

  private fun resolveSelectableBackground(): Int {
    val tv = TypedValue()
    return if (
      themedContext.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
    ) {
      tv.resourceId
    } else {
      0
    }
  }

  private fun roundedRect(fillColor: Int, strokeColor: Int, radiusPx: Int, strokePx: Int): GradientDrawable {
    return GradientDrawable().apply {
      shape = GradientDrawable.RECTANGLE
      cornerRadius = radiusPx.toFloat()
      setColor(fillColor)
      if (strokePx > 0) setStroke(strokePx, strokeColor)
    }
  }

  private fun dp(value: Int): Int {
    return (value * resources.displayMetrics.density + 0.5f).toInt()
  }

  private inner class AppListAdapter(
    private val primaryColor: Int,
    private val secondaryColor: Int,
  ) : BaseAdapter() {

    private var items: List<AppTarget> = emptyList()
    private val rippleResId = resolveSelectableBackground()

    fun submitList(newItems: List<AppTarget>) {
      items = newItems
      notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): AppTarget = items[position]

    override fun getItemId(position: Int): Long = items[position].key.hashCode().toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
      val holder: RowHolder
      val rowView: View
      if (convertView == null) {
        val row =
          LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(4), dp(8), dp(4), dp(8))
            if (rippleResId != 0) setBackgroundResource(rippleResId)
          }
        val iconView =
          ImageView(themedContext).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
          }
        row.addView(
          iconView,
          LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(14) },
        )
        val textCol =
          LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
          }
        val labelView =
          TextView(themedContext).apply {
            setTextColor(primaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
          }
        val subView =
          TextView(themedContext).apply {
            setTextColor(secondaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
          }
        textCol.addView(labelView)
        textCol.addView(subView)
        row.addView(
          textCol,
          LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        holder = RowHolder(iconView, labelView, subView)
        row.tag = holder
        rowView = row
      } else {
        rowView = convertView
        holder = convertView.tag as RowHolder
      }

      val target = items[position]
      holder.label.text = target.label
      if (target.showSubtitle) {
        holder.subtitle.text = target.activityLabel
        holder.subtitle.visibility = View.VISIBLE
      } else {
        holder.subtitle.visibility = View.GONE
      }
      val cachedIcon =
        iconCache.getOrPut(target.key) {
          target.loadIcon?.invoke()
        }
      holder.icon.setImageDrawable(cachedIcon)
      holder.icon.contentDescription = target.label
      return rowView
    }
  }

  private class RowHolder(
    val icon: ImageView,
    val label: TextView,
    val subtitle: TextView,
  )

  /** Caps dialog list height relative to available window height without hardcoded screen pixels. */
  private class MaxHeightFrameLayout(context: Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
      val availableHeight = resources.displayMetrics.heightPixels
      val ratioCap = (availableHeight * 0.45f).toInt().coerceAtLeast(1)
      val incomingMode = MeasureSpec.getMode(heightMeasureSpec)
      val incomingSize = MeasureSpec.getSize(heightMeasureSpec)
      val maxAllowed =
        if (incomingMode == MeasureSpec.UNSPECIFIED) ratioCap else minOf(ratioCap, incomingSize)
      val boundedHeightSpec = MeasureSpec.makeMeasureSpec(maxAllowed, MeasureSpec.AT_MOST)
      super.onMeasure(widthMeasureSpec, boundedHeightSpec)
    }
  }

  private companion object {
    const val COLOR_ACCENT = 0xFF3B82F6.toInt()
    const val COLOR_SEARCH_BG = 0x22FFFFFF
    const val COLOR_PILL_STROKE = 0x44FFFFFF
    const val COLOR_SECONDARY_TEXT = 0xB3FFFFFF.toInt()
  }
}
