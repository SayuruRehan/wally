@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package io.github.sayururehan.wally.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sayururehan.wally.R
import io.github.sayururehan.wally.core.Categories
import io.github.sayururehan.wally.core.Category
import io.github.sayururehan.wally.core.CategoryInfo
import io.github.sayururehan.wally.core.Money
import io.github.sayururehan.wally.dayOf
import io.github.sayururehan.wally.zone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// The building blocks every screen is made of.

/** Whole rupees. */
internal fun rs(minor: Long) = Money.format(minor, cents = false)

/** The names and icons the user sees for categories. */
val LocalCategories = compositionLocalOf { Categories() }
@Composable fun Category.label() = LocalCategories.current.label(this)

private val categoryIcons = mapOf(
    "food" to R.drawable.ic_food, "groceries" to R.drawable.ic_groceries, "transport" to R.drawable.ic_transport, "shopping" to R.drawable.ic_shopping,
    "bills" to R.drawable.ic_bills, "entertainment" to R.drawable.ic_entertainment, "software" to R.drawable.ic_software, "health" to R.drawable.ic_health,
    "travel" to R.drawable.ic_travel, "education" to R.drawable.ic_education, "cash" to R.drawable.ic_cash, "transfers" to R.drawable.ic_transfers,
    "income" to R.drawable.ic_income, "other" to R.drawable.ic_other, "key" to R.drawable.ic_key, "family" to R.drawable.ic_family, "pets" to R.drawable.ic_pets,
    "baby" to R.drawable.ic_baby, "gift" to R.drawable.ic_gift, "sport" to R.drawable.ic_sport, "clothes" to R.drawable.ic_clothes, "beauty" to R.drawable.ic_beauty,
    "repairs" to R.drawable.ic_repairs, "garden" to R.drawable.ic_garden, "giving" to R.drawable.ic_giving, "work" to R.drawable.ic_work, "fuel" to R.drawable.ic_fuel,
    "bus" to R.drawable.ic_bus, "phone" to R.drawable.ic_phone, "furniture" to R.drawable.ic_furniture, "music" to R.drawable.ic_music, "books" to R.drawable.ic_books,
    "savings" to R.drawable.ic_savings, "coffee" to R.drawable.ic_coffee, "bank" to R.drawable.ic_bank, "card" to R.drawable.ic_card, "tag" to R.drawable.ic_tag,
)
@DrawableRes fun categoryIcon(name: String) = categoryIcons[name] ?: R.drawable.ic_tag

@Composable
fun Ic(@DrawableRes id: Int, description: String? = null, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp) =
    Icon(painterResource(id), description, modifier.size(size), tint)

/** A group of related rows or facts. Panels never hold other panels. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(16.dp), gap: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    val inside = @Composable { Column(Modifier.fillMaxWidth().padding(padding), Arrangement.spacedBy(gap), content = content) }
    if (onClick == null) Surface(modifier.fillMaxWidth(), shape, color, content = inside) else Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color, content = inside)
}

/** For panels made of rows that reach the edges. */
val RowsPadding = PaddingValues(vertical = 8.dp)

@Composable
fun Section(title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            action?.invoke()
        }
        content()
    }

/** One line in a panel: what it is on the left, its value on the right. */
@Composable
fun Item(
    title: String, detail: String? = null, @DrawableRes icon: Int? = null, value: String? = null, valueColor: Color = MaterialTheme.colorScheme.onSurface,
    opens: Boolean = false, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) = Row(
    Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    if (icon != null) Ic(icon, tint = muted)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = muted)
    }
    if (value != null) Text(value, style = MaterialTheme.typography.bodyLarge, color = valueColor, maxLines = 1)
    trailing?.invoke()
    if (opens) Ic(R.drawable.ic_right, tint = muted, size = 20.dp)
}

/** The whole row switches it, not only the switch. */
@Composable
fun Toggle(title: String, detail: String?, on: Boolean, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onChange: (Boolean) -> Unit) = Row(
    modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    if (icon != null) Ic(icon, tint = muted)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = muted)
    }
    Switch(on, null)
}

/** The main action of a view. One at most. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, shape = MaterialTheme.shapes.medium) { Text(text) }

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Button(
    onClick, modifier.heightIn(min = 48.dp), enabled, shape = MaterialTheme.shapes.medium,
    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer),
) { Text(text) }

@Composable
fun LinkButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, modifier, enabled, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(text) }

/** Something that needs the user's attention, with what they can do about it. */
@Composable
fun ActionCard(@DrawableRes icon: Int, title: String, detail: String, tint: Color = muted, onClick: (() -> Unit)? = null, actions: (@Composable () -> Unit)? = null) =
    Panel(onClick = onClick, padding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (actions != null) 4.dp else 16.dp), gap = 4.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Ic(icon, tint = tint)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            if (onClick != null) Ic(R.drawable.ic_right, modifier = Modifier.align(Alignment.CenterVertically), tint = muted, size = 20.dp)
        }
        // Lines the actions up with the text above.
        if (actions != null) FlowRow(Modifier.padding(start = 28.dp)) { actions() }
    }

@Composable
fun BackBar(title: String, onBack: () -> Unit) =
    TopAppBar({ Text(title) }, navigationIcon = { IconButton(onBack) { Ic(R.drawable.ic_back, "Back") } })

/** A chip that is on or off. When on it is filled with ink, so a selection stands out at a glance. */
@Composable
fun Chip(text: String, on: Boolean, @DrawableRes icon: Int? = null, opens: Boolean = false, onClick: () -> Unit) = FilterChip(
    on, onClick, { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    Modifier.heightIn(min = 40.dp), shape = RoundedCornerShape(12.dp),
    leadingIcon = icon?.let { { Ic(it, size = 18.dp) } },
    trailingIcon = if (opens) ({ Ic(R.drawable.ic_down, size = 18.dp) }) else null,
    colors = FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow, labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = muted, selectedContainerColor = MaterialTheme.colorScheme.inverseSurface,
        selectedLabelColor = MaterialTheme.colorScheme.inverseOnSurface, selectedLeadingIconColor = MaterialTheme.colorScheme.inverseOnSurface,
        selectedTrailingIconColor = MaterialTheme.colorScheme.inverseOnSurface,
    ),
    border = FilterChipDefaults.filterChipBorder(true, on, borderColor = MaterialTheme.colorScheme.outlineVariant, selectedBorderColor = Color.Transparent),
)

@Composable
fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    Text(title, Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    content()
}

data class Tick<T>(val key: T, val label: String, val value: String? = null, @DrawableRes val icon: Int? = null)

/** Picks any number of [items]. An empty [selected] means all of them, so leaving one out is a single tap. */
@Composable
fun <T> TickSheet(title: String, ticks: List<Tick<T>>, selected: Set<T>, onChange: (Set<T>) -> Unit, onClose: () -> Unit) {
    val all = ticks.map { it.key }.toSet()
    var ticked by remember { mutableStateOf(if (selected.isEmpty()) all else selected intersect all) }
    // With nothing ticked there would be nothing to show, so the last choice stays in use until something is.
    fun set(now: Set<T>) { ticked = now; if (now.isNotEmpty()) onChange(if (now == all) emptySet() else now) }
    Sheet(title, onClose) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp)) {
            LinkButton("Select all", enabled = ticked != all) { set(all) }
            LinkButton("Clear", enabled = ticked.isNotEmpty()) { set(emptySet()) }
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(ticks, key = { it.label }) { i ->
                val on = i.key in ticked
                Row(
                    Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { set(if (on) ticked - i.key else ticked + i.key) }.defaultMinSize(minHeight = 52.dp).padding(horizontal = 24.dp),
                    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                ) {
                    if (i.icon != null) Ic(i.icon, tint = muted)
                    Text(i.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (i.value != null) Note(i.value)
                    Checkbox(on, null)
                }
            }
        }
        MainButton("Done", Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), enabled = ticked.isNotEmpty(), onClick = onClose)
    }
}

@Composable
fun categoryTicks(categories: List<CategoryInfo>, spent: (Category) -> Long) =
    categories.map { c -> Tick(c.category, c.label, spent(c.category).takeIf { it != 0L }?.let(::rs), categoryIcon(c.icon)) }

/** Chips for picking one category, or several where [selected] holds more. */
@Composable
fun CategoryChips(categories: List<CategoryInfo>, selected: Set<Category>, onClick: (Category) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.forEach { c -> Chip(c.label, c.category in selected, categoryIcon(c.icon)) { onClick(c.category) } }
    }

@Composable
fun Bar(share: Float, color: Color, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
    if (share > 0f) Box(Modifier.fillMaxWidth(share.coerceIn(0.015f, 1f)).height(6.dp).background(color, RoundedCornerShape(3.dp)))
}

/** An amount with a bar to compare it by. [first] marks the largest one. */
@Composable
fun BarRow(label: String, minor: Long, max: Long, first: Boolean, @DrawableRes icon: Int? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    if (icon != null) Ic(icon, tint = muted)
    Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(rs(minor), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        }
        Bar(if (max > 0) minor.toFloat() / max else 0f, if (first) MaterialTheme.colorScheme.primary else barColor)
    }
}

/** What to show where a list or chart has nothing yet. */
@Composable
fun Empty(@DrawableRes icon: Int, title: String, detail: String, action: (@Composable () -> Unit)? = null) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Ic(icon, tint = muted, size = 32.dp)
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(detail, color = muted, textAlign = TextAlign.Center)
    action?.invoke()
}

/** Secondary text. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

internal val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** Picks a day and keeps the time. [quick] offers today and yesterday first, for something new. */
@Composable
fun DateChips(at: Long, quick: Boolean, onChange: (Long) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    val day = dayOf(at)
    fun set(d: LocalDate) = onChange(Instant.ofEpochMilli(at).atZone(zone).with(d).toInstant().toEpochMilli())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (quick) {
            Chip("Today", day == today) { set(today) }
            Chip("Yesterday", day == today.minusDays(1)) { set(today.minusDays(1)) }
        }
        val other = !quick || day < today.minusDays(1)
        Chip(if (other) dayLabel(day) else "Another day", other && quick, R.drawable.ic_calendar) { picking = true }
    }
    if (picking) {
        // The picker works in UTC days, so convert there and back without shifting the date.
        val picker = rememberDatePickerState(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { picking = false },
            confirmButton = { LinkButton("OK") { picker.selectedDateMillis?.let { set(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; picking = false } },
            dismissButton = { LinkButton("Cancel") { picking = false } },
        ) { DatePicker(picker) }
    }
}
