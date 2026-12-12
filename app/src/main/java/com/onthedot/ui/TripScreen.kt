package com.onthedot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TransferWithinAStation
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onthedot.OnTheDotApp
import com.onthedot.domain.LatLon
import com.onthedot.domain.Lines
import com.onthedot.domain.Network
import com.onthedot.domain.StationSearch
import com.onthedot.live.currentLocation

/**
 * A favourite's From, To and lines in one form, for adding and editing. The field in use suggests a few
 * stations: nearby ones first for the From, then recent ones, then A-Z once you type. The line field offers every line with a direct train, all on to begin with. Nothing is
 * saved until the tick. Changing the From keeps the To unless there is no direct train to it.
 */
@Composable
fun TripScreen(
    app: OnTheDotApp,
    initialFrom: String?,
    initialTo: String?,
    initialLines: List<String>,
    onDone: (from: String, to: String, lines: List<String>) -> Unit,
    /** Null when adding one. */
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val network = app.network
    val context = LocalContext.current
    val recent by app.repo.recentStations.collectAsStateWithLifecycle(emptyList())
    val location by remember { currentLocation(context.applicationContext) }.collectAsStateWithLifecycle(null)
    var from by rememberSaveable { mutableStateOf(initialFrom) }
    var to by rememberSaveable { mutableStateOf(initialTo) }
    /** The field being typed in: "from", "to" or null. */
    var active by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val direct = remember(from, to) { direct(network, from, to) }
    var lines by rememberSaveable { mutableStateOf(direct.filter { it in initialLines }.ifEmpty { direct }) }
    val fromFocus = remember { FocusRequester() }
    val toFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    fun activate(field: String) {
        if (active != field) query = ""
        active = field
    }

    fun pick(id: String) {
        val oldFrom = from
        val oldTo = to
        if (active == "from") from = id else to = id
        if (from != null && to != null && direct(network, from, to).isEmpty()) to = null
        if (from != oldFrom || to != oldTo) lines = direct(network, from, to)
        query = ""
        active = null
        when {
            from == null -> fromFocus.requestFocus()
            to == null -> toFocus.requestFocus()
            else -> focusManager.clearFocus()
        }
    }

    val reversible = remember(from, to) { direct(network, to, from) }
    fun reverse() {
        from = to.also { to = from }
        lines = reversible.filter { it in lines }.ifEmpty { reversible }
        query = ""
        active = null
        focusManager.clearFocus()
    }

    PillScreen(
        pill = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            onDelete?.let { IconButton(onClick = it) { Icon(Icons.Outlined.Delete, "Delete") } }
            IconButton(onClick = ::reverse, enabled = reversible.isNotEmpty()) { Icon(Icons.Default.SwapVert, "Reverse direction") }
            PillDot(Icons.Default.Check, "Save", enabled = lines.isNotEmpty()) { from?.let { f -> to?.let { t -> onDone(f, t, lines) } } }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = PILL_SPACE),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StationField("From", from?.let(network::station)?.name, active == "from", query, { query = it }, fromFocus) { activate("from") }
            if (active == "from") Suggestions(network, null, query, location, recent, ::pick)
            StationField("To", to?.let(network::station)?.name, active == "to", query, { query = it }, toFocus) { activate("to") }
            if (active == "to") Suggestions(network, from, query, null, recent, ::pick)
            LineField(direct, lines) { line ->
                // At least one line stays on.
                val next = direct.filter { (it in lines) != (it == line) }
                if (next.isNotEmpty()) lines = next
            }
        }
    }
    LaunchedEffect(Unit) { if (initialFrom == null && from == null) fromFocus.requestFocus() }
}

private fun direct(network: Network, from: String?, to: String?): List<String> =
    if (from == null || to == null) emptyList() else network.directLines(from, to)

/** Shows the chosen [station], or a search box with the station as its hint while [active]. */
@Composable
private fun StationField(
    label: String,
    station: String?,
    active: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    focus: FocusRequester,
    onActive: () -> Unit,
) {
    OutlinedTextField(
        value = if (active) query else station.orEmpty(),
        onValueChange = { if (active) onQuery(it) },
        label = { Text(label) },
        placeholder = { if (station != null) Text(station) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) onActive() },
    )
}

/** The lines to show trains from, drawn as a field to match the other two. Empty until both stations are set. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineField(direct: List<String>, chosen: List<String>, onToggle: (String) -> Unit) = Box(
    // The same gap text fields leave above themselves for their label.
    Modifier.padding(top = 8.dp),
) {
    val padding = if (direct.isEmpty()) 16.dp else 8.dp
    OutlinedTextFieldDefaults.DecorationBox(
        value = direct.joinToString(),
        innerTextField = {
            FlowRow(Modifier.fillMaxWidth().heightIn(min = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                direct.forEach { line ->
                    FilterChip(
                        selected = line in chosen,
                        onClick = { onToggle(line) },
                        label = { Text(Lines.name(line)) },
                        leadingIcon = { LineDot(line) },
                    )
                }
            }
        },
        enabled = direct.isNotEmpty(),
        singleLine = false,
        visualTransformation = VisualTransformation.None,
        interactionSource = remember { MutableInteractionSource() },
        label = { Text("Line") },
        contentPadding = OutlinedTextFieldDefaults.contentPadding(top = padding, bottom = padding),
    )
}

/** With a [from], only stations with a direct train can be picked. Others that match come last, greyed out. */
@Composable
private fun Suggestions(
    network: Network,
    from: String?,
    query: String,
    location: LatLon?,
    recent: List<String>,
    onPick: (String) -> Unit,
) {
    val options = remember(from) { if (from == null) network.stations else network.destinationsFrom(from) }
    val matches = remember(options, query, location, recent) { StationSearch.suggest(options, query, location, recent) }
    val needChange = remember(options, query, matches) {
        if (from == null || query.isBlank()) emptyList()
        else StationSearch.suggest(network.stations.filter { it.id != from && it !in options }, query, null, emptyList())
            .take(StationSearch.MAX - matches.size)
    }
    Column {
        matches.forEach { (s, why) ->
            SuggestionRow(s.name, why, if (from == null) network.linesAt(s.id) else network.directLines(from, s.id)) { onPick(s.id) }
        }
        needChange.forEach { SuggestionRow(it.station.name, it.why, emptyList(), onClick = null) }
        if (query.isNotBlank() && matches.isEmpty() && needChange.isEmpty()) {
            Icon(
                Icons.Default.SearchOff, "No stations found", Modifier.padding(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** [onClick] null means the station needs a change, so it can't be picked. */
@Composable
private fun SuggestionRow(name: String, why: StationSearch.Why, lineIds: List<String>, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }
            .alpha(if (onClick == null) 0.4f else 1f)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val hint = MaterialTheme.colorScheme.onSurfaceVariant
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            when (why) {
                StationSearch.Why.NEAR -> Icon(Icons.Default.NearMe, "Nearby", Modifier.size(16.dp), tint = hint)
                StationSearch.Why.RECENT -> Icon(Icons.Default.History, "Recent", Modifier.size(16.dp), tint = hint)
                StationSearch.Why.NAME -> {}
            }
        }
        lineIds.forEach { LineDot(it) }
        if (onClick == null) Icon(Icons.Default.TransferWithinAStation, "Needs a change", Modifier.size(20.dp))
    }
}
