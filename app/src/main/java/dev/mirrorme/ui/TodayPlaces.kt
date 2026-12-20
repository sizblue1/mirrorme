package dev.mirrorme.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.mirrorme.Prefs
import dev.mirrorme.analysis.Guess
import dev.mirrorme.analysis.Repo
import dev.mirrorme.analysis.TimelineItem
import dev.mirrorme.data.Place
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun NumberDot(label: String, color: Color) {
    Box(Modifier.size(22.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = if (label.length > 2) 9.sp else 11.sp, fontWeight = FontWeight.Bold)
    }
}

private fun dayName(d: LocalDate) = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN)

/** "12월 7일(토)", 올해가 아니면 앞에 연도. */
internal fun shortDate(d: LocalDate): String {
    val base = "${d.monthValue}월 ${d.dayOfMonth}일(${dayName(d)})"
    return if (d.year == LocalDate.now().year) base else "${d.year}년 $base"
}

/** 사용자가 이름을 붙이지 않고 "장소 N"으로 남아 있는 곳. */
internal fun isAutoName(p: Place) = !p.userNamed && p.name.startsWith("장소 ")

/** 화면에 보여 줄 이름: 직접 붙인 이름 > 지도 서비스 추정 이름 > "장소 N". */
internal fun titleFor(p: Place, g: List<Guess>?): String =
    if (isAutoName(p) && !g.isNullOrEmpty()) g.first().name else p.name

internal fun isGuessed(p: Place, g: List<Guess>?) = isAutoName(p) && !g.isNullOrEmpty()

internal fun guessLine(g: Guess) = "${g.category} · ${g.distanceM}m · ${g.source}"

@Composable
internal fun SmallBadge(text: String, color: Color) {
    Text(
        text,
        fontSize = 10.sp, color = color, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(color.copy(alpha = 0.14f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

// 달력(DatePicker)은 UTC 자정 기준 밀리초를 쓴다
private fun LocalDate.toUtcMs() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.utcToDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePick(current: LocalDate, first: LocalDate?, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    val minMs = first?.toUtcMs() ?: Long.MIN_VALUE
    val maxMs = today.toUtcMs()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current.toUtcMs(),
        yearRange = (first?.year ?: (today.year - 1))..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in minMs..maxMs
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(it.utcToDate()) }
                onDismiss()
            }) { Text("이 날 보기") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    ) {
        DatePicker(
            state = state,
            title = {
                Text(
                    if (first != null) "${shortDate(first)}부터 기록이 있어요" else "날짜 고르기",
                    Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            },
        )
    }
}

// ───────────────────────── 오늘 ─────────────────────────

@Composable
fun TodayScreen(
    repo: Repo,
    refresh: Int,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    var data by remember { mutableStateOf<Repo.TodayData?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<MapPin?>(null) }
    var picking by remember { mutableStateOf(false) }
    var firstDate by remember { mutableStateOf<LocalDate?>(null) }
    val addr = remember { mutableStateMapOf<Long, String>() }
    val guesses = remember { mutableStateMapOf<Long, List<Guess>>() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    LaunchedEffect(refresh) { firstDate = repo.firstRecordDate() }
    LaunchedEffect(date, refresh, resumeTick) { data = repo.day(date) }

    val d = data?.takeIf { it.date == date }
    // 그날 처음 들른 순서대로 번호를 붙인다 (같은 곳을 다시 가면 같은 번호)
    val order = remember(d) {
        d?.summary?.items?.filterIsInstance<TimelineItem.AtPlace>()?.map { it.placeId }?.distinct().orEmpty()
    }
    val pins = order.mapIndexedNotNull { i, id ->
        d?.places?.get(id)?.let { MapPin(id, it.lat, it.lng, titleFor(it, guesses[id]), "${i + 1}", placeColor(id).toArgb()) }
    }
    val route = remember(d) { d?.route?.map { GeoPoint(it.lat, it.lng) }.orEmpty() }
    LaunchedEffect(d) {
        focus = null
        if (d == null) return@LaunchedEffect
        for (id in order) {
            if (addr.containsKey(id)) continue
            val p = d.places[id] ?: continue
            addr[id] = repo.address(p) ?: ""
        }
    }
    // "장소 N"으로 남은 곳은 지도 서비스로 실제 이름을 추정한다
    LaunchedEffect(d) {
        if (d == null) return@LaunchedEffect
        val night = d.date.atTime(3, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val overnightIds = d.summary.items.filterIsInstance<TimelineItem.AtPlace>()
            .filter { night in it.start..it.end }.map { it.placeId }.toSet()
        for (id in order) {
            if (guesses.containsKey(id)) continue
            val p = d.places[id] ?: continue
            if (!isAutoName(p)) continue
            guesses[id] = repo.guesses(p, id in overnightIds)
        }
    }

    if (picking) {
        DatePick(date, firstDate, onPick = onDateChange, onDismiss = { picking = false })
    }

    // 날짜 줄은 목록 밖에 고정해서, 지도나 목록이 그 위를 덮지 못하게 한다
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onDateChange(date.minusDays(1)) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "전날")
                }
                Column(
                    Modifier.weight(1f).clickable { picking = true }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${date.monthValue}월 ${date.dayOfMonth}일 ${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        )
                        Icon(
                            Icons.Filled.DateRange, "날짜 고르기",
                            Modifier.padding(start = 6.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        if (date == LocalDate.now()) "오늘 · 눌러서 날짜 고르기" else "${date.year}년 · 눌러서 날짜 고르기",
                        color = MaterialTheme.colorScheme.primary, fontSize = 12.sp,
                    )
                }
                IconButton(onClick = { onDateChange(date.plusDays(1)) }, enabled = date < LocalDate.now()) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "다음 날")
                }
            }
            if (date != LocalDate.now()) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { onDateChange(LocalDate.now()) }) { Text("오늘로 돌아가기") }
                }
            }
        }
        TodayBody(repo, context, d, order, pins, route, focus, addr, guesses, onFocus = { focus = it }, onOpenSettings = onOpenSettings,
            modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TodayBody(
    repo: Repo,
    context: android.content.Context,
    d: Repo.TodayData?,
    order: List<Long>,
    pins: List<MapPin>,
    route: List<GeoPoint>,
    focus: MapPin?,
    addr: Map<Long, String>,
    guesses: Map<Long, List<Guess>>,
    onFocus: (MapPin?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
) {
    LazyColumn(modifier.fillMaxWidth().clipToBounds().padding(horizontal = 20.dp)) {
        if (!hasAllPermissions(context) || !Prefs.trackingOn(context)) {
            item {
                Card(Modifier.fillMaxWidth().padding(top = 12.dp).clickable { onOpenSettings() }) {
                    Column(Modifier.padding(16.dp)) {
                        Text("기록이 아직 꺼져 있어요", fontWeight = FontWeight.SemiBold)
                        Text("설정 탭에서 권한을 허용하고 기록을 켜 주세요.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (d == null) {
            item { Hint("불러오는 중…") }
            return@LazyColumn
        }
        val s = d.summary
        item {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat(dur(s.screenTimeMs), "화면 사용", Modifier.weight(1f))
                Stat("${s.screenOnCount}회", "화면 켬", Modifier.weight(1f))
                Stat(hm(s.firstOn), "첫 사용", Modifier.weight(1f))
            }
        }
        if (pins.isNotEmpty() || route.size >= 2) {
            item {
                PlaceMap(pins, route, focus, Modifier.fillMaxWidth().padding(top = 20.dp).height(280.dp))
                Text("선은 기록된 이동 경로예요. 아래 일정을 누르면 지도가 그곳으로 이동해요.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
        item { SectionTitle("동선") }
        if (s.items.isEmpty()) item { Hint("이 날은 머문 곳이 기록되지 않았어요. 한 곳에 10분 이상 있으면 여기에 나타나요.") }
        items(s.items) { item ->
            when (item) {
                is TimelineItem.AtPlace -> {
                    val p = d.places[item.placeId]
                    val n = order.indexOf(item.placeId) + 1
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onFocus(pins.firstOrNull { it.id == item.placeId }) }
                            .padding(vertical = 6.dp),
                    ) {
                        Text(hm(item.start), Modifier.width(52.dp), fontWeight = FontWeight.Medium)
                        NumberDot("$n", placeColor(item.placeId))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            val g = guesses[item.placeId]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p?.let { titleFor(it, g) } ?: "알 수 없는 곳", fontWeight = FontWeight.SemiBold)
                                if (p != null && isGuessed(p, g)) {
                                    Spacer(Modifier.width(6.dp))
                                    SmallBadge("추정", MaterialTheme.colorScheme.secondary)
                                }
                            }
                            if (p != null && isGuessed(p, g)) {
                                Text("${p.name} · ${guessLine(g!!.first())}", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            addr[item.placeId]?.takeIf { it.isNotEmpty() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Text("${hm(item.start)}–${hm(item.end)} · ${dur(item.end - item.start)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (item.topApps.isNotEmpty()) {
                                Text(item.topApps.joinToString("  ") { (pkg, ms) -> "${repo.appLabel(pkg)} ${dur(ms)}" },
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                is TimelineItem.Moving -> Row(Modifier.padding(vertical = 2.dp)) {
                    Spacer(Modifier.width(52.dp))
                    Text("  ↓ 이동 ${dur(item.end - item.start)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { SectionTitle("많이 쓴 앱") }
        if (s.topApps.isEmpty()) item { Hint("사용 기록 접근을 허용하면 앱별 사용 시간이 보여요.") }
        items(s.topApps) { (pkg, ms) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(repo.appLabel(pkg), Modifier.weight(1f))
                Text(dur(ms), fontWeight = FontWeight.Medium)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

// ───────────────────────── 장소 ─────────────────────────

private enum class PlaceFilter(val label: String) { SPECIAL("특별한 곳"), FREQUENT("자주 가는 곳"), ALL("전체") }

@Composable
private fun KindBadge(kind: Repo.PlaceKind) {
    val c = if (kind == Repo.PlaceKind.SPECIAL) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
    SmallBadge(kind.label, c)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlacesScreen(repo: Repo, refresh: Int, modifier: Modifier, onOpenDate: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<List<Repo.PlaceStat>?>(null) }
    var editing by remember { mutableStateOf<Place?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<MapPin?>(null) }
    var expanded by remember { mutableStateOf<Long?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(PlaceFilter.SPECIAL) }
    val addr = remember { mutableStateMapOf<Long, String>() }
    LaunchedEffect(refresh, reload) { stats = repo.placeStats() }
    val guesses = remember { mutableStateMapOf<Long, List<Guess>>() }
    LaunchedEffect(stats) {
        stats?.forEach { s -> if (!addr.containsKey(s.place.id)) addr[s.place.id] = repo.address(s.place) ?: "" }
    }
    // 특별한 곳부터 지도 서비스로 실제 이름 후보를 찾는다 (한 곳씩 차례로)
    LaunchedEffect(stats) {
        val list = stats ?: return@LaunchedEffect
        val ordered = list.sortedBy { if (it.kind == Repo.PlaceKind.SPECIAL) 0 else 1 }
        for (s in ordered) {
            if (guesses.containsKey(s.place.id)) continue
            guesses[s.place.id] = repo.guesses(s.place, s.overnight)
        }
    }

    val all = stats.orEmpty()
    val q = query.trim()
    // 검색어가 있으면 종류와 상관없이 모든 장소에서 찾는다
    val shown = if (q.isNotEmpty()) {
        all.filter { s ->
            s.place.name.contains(q, ignoreCase = true) ||
                (addr[s.place.id] ?: "").contains(q, ignoreCase = true) ||
                guesses[s.place.id].orEmpty().any { it.name.contains(q, ignoreCase = true) || it.category.contains(q, ignoreCase = true) }
        }
    } else when (filter) {
        PlaceFilter.SPECIAL -> all.filter { it.kind == Repo.PlaceKind.SPECIAL }
        PlaceFilter.FREQUENT -> all.filter { it.kind != Repo.PlaceKind.SPECIAL }
        PlaceFilter.ALL -> all
    }
    val pins = shown.mapIndexed { i, s ->
        MapPin(s.place.id, s.place.lat, s.place.lng, titleFor(s.place, guesses[s.place.id]), "${i + 1}", placeColor(s.place.id).toArgb())
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("장소", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(30) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("이름·주소·종류로 검색 (예: 태안, 카페, 해수욕장)") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "검색어 지우기") }
                },
            )
            if (q.isEmpty()) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaceFilter.entries.forEach { f ->
                        val count = when (f) {
                            PlaceFilter.SPECIAL -> all.count { it.kind == Repo.PlaceKind.SPECIAL }
                            PlaceFilter.FREQUENT -> all.count { it.kind != Repo.PlaceKind.SPECIAL }
                            PlaceFilter.ALL -> all.size
                        }
                        FilterChip(selected = filter == f, onClick = { filter = f; focus = null }, label = { Text("${f.label} $count") })
                    }
                }
                Text(
                    when (filter) {
                        PlaceFilter.SPECIAL -> "집·회사가 아니고 3일 이하로 들른 곳이에요. 여행지나 처음 가 본 가게를 찾기 좋아요."
                        PlaceFilter.FREQUENT -> "집, 회사, 그리고 4일 이상 다닌 곳이에요."
                        PlaceFilter.ALL -> "최근에 간 곳부터 보여요."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            } else {
                Text("모든 장소에서 \"$q\" 검색 결과 ${shown.size}곳", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 10.dp))
            }
        }
        if (pins.isNotEmpty()) {
            PlaceMap(pins, emptyList(), focus, Modifier.fillMaxWidth().height(240.dp))
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 20.dp)) {
            when {
                stats == null -> item { Hint("기록 전체에서 장소를 정리하는 중…") }
                shown.isEmpty() && q.isNotEmpty() -> item { Hint("\"$q\"에 맞는 장소가 없어요. 주소가 아직 안 불러와졌다면 잠시 뒤 다시 찾아보세요.") }
                shown.isEmpty() -> item { Hint("아직 이 분류에 들어가는 장소가 없어요.") }
            }
            itemsIndexed(shown, key = { _, s -> s.place.id }) { i, s ->
                val p = s.place
                val open = expanded == p.id
                Column(
                    Modifier.fillMaxWidth()
                        .clickable {
                            focus = pins.firstOrNull { it.id == p.id }
                            expanded = if (open) null else p.id
                        }
                        .padding(vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NumberDot("${i + 1}", placeColor(p.id))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            val g = guesses[p.id]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(titleFor(p, g), fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(6.dp))
                                KindBadge(s.kind)
                                if (isGuessed(p, g)) {
                                    Spacer(Modifier.width(4.dp))
                                    SmallBadge("추정", MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            if (isGuessed(p, g)) {
                                Text("${p.name} · ${guessLine(g!!.first())}", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val a = addr[p.id]
                            Text(
                                when {
                                    a == null -> "주소 찾는 중…"
                                    a.isEmpty() -> "주소를 찾지 못했어요"
                                    else -> a
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                            )
                            val far = s.fromHomeKm?.takeIf { s.kind != Repo.PlaceKind.HOME }?.let {
                                if (it < 1) " · 집 근처" else " · 집에서 %.0fkm".format(it)
                            } ?: ""
                            val last = Instant.ofEpochMilli(s.lastVisit).atZone(ZoneId.systemDefault()).toLocalDate()
                            Text("${s.days.size}일 방문 · 마지막 ${shortDate(last)}$far",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (open) {
                        Column(Modifier.padding(start = 34.dp, top = 8.dp)) {
                            GuessCandidates(
                                guesses = guesses[p.id],
                                onUse = { g -> scope.launch { repo.renamePlace(p, g.name); reload++ } },
                                onOpen = { url -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) } },
                            )
                            Text("방문한 날 (누르면 그날 동선으로 이동)", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                s.days.take(14).forEach { day ->
                                    AssistChip(onClick = { onOpenDate(day) }, label = { Text(shortDate(day)) })
                                }
                            }
                            if (s.days.size > 14) {
                                Text("외 ${s.days.size - 14}일", style = MaterialTheme.typography.labelSmall)
                            }
                            Text("머문 시간 합계 ${dur(s.totalMs)} · %.4f, %.4f".format(p.lat, p.lng),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp))
                            Row {
                                TextButton(onClick = { editing = p }) { Text("이름 바꾸기") }
                                TextButton(onClick = { openInMaps(context, p.lat, p.lng, p.name) }) { Text("지도 앱으로 열기") }
                            }
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }

    editing?.let { p ->
        var name by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("장소 이름") },
            text = {
                Column {
                    addr[p.id]?.takeIf { it.isNotEmpty() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it.take(20) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { repo.renamePlace(p, name); editing = null; reload++ }
                }) { Text("저장") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("취소") } },
        )
    }
}

/** 장소를 펼쳤을 때 보이는 "근처 장소 후보" 목록. 하나를 골라 이름으로 저장할 수 있다. */
@Composable
private fun GuessCandidates(guesses: List<Guess>?, onUse: (Guess) -> Unit, onOpen: (String) -> Unit) {
    Text("이 근처 장소 후보 (지도 서비스 기준)", style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    when {
        guesses == null -> Text("찾는 중…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        guesses.isEmpty() -> Text("근처에서 이름 있는 장소를 찾지 못했어요. 설정에서 카카오 키를 넣으면 더 잘 찾아요.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        else -> {
            guesses.forEachIndexed { i, g ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1f).let { m -> g.url?.let { u -> m.clickable { onOpen(u) } } ?: m },
                    ) {
                        Text(
                            (if (i == 0) "1순위 · " else "") + g.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Text("${g.category} · ${g.distanceM}m" + if (g.url != null) " · 눌러서 지도에서 보기" else "",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { onUse(g) }) { Text("이 이름 쓰기") }
                }
            }
            Text(
                if (guesses.first().source == "카카오맵") "장소 정보: 카카오맵" else "장소 정보: © OpenStreetMap 기여자",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            )
        }
    }
}
