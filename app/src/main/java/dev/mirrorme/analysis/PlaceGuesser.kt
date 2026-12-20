package dev.mirrorme.analysis

import android.content.Context
import dev.mirrorme.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** 좌표 근처에서 찾은 장소 후보. */
data class Guess(
    val name: String,
    val category: String,
    val distanceM: Int,
    val source: String, // "카카오맵" 또는 "OpenStreetMap"
    val url: String?,
)

/** 카카오 키가 잘못됐거나 카카오맵 사용 설정이 꺼져 있을 때. */
class KakaoKeyException(message: String) : IOException(message)

/**
 * 머문 곳의 좌표로 "실제로 어디였는지" 추정한다.
 *  - 카카오 REST API 키가 있으면 카카오맵 장소 검색(카테고리별, 가까운 순)을 쓴다.
 *    카카오 이용 정책상 결과는 기기에 저장하지 않고 앱이 켜져 있는 동안만 메모리에 둔다.
 *  - 키가 없으면 OpenStreetMap(Nominatim 역지오코딩 + Overpass 주변 검색)을 쓰고, 결과를 기기에 저장한다.
 * 오래 머문 곳일수록 주차장·주유소보다 식당·카페·숙소일 가능성이 높으므로 그런 종류에 가산점을 준다.
 */
object PlaceGuesser {
    private val kakaoMem = HashMap<String, List<Guess>>()
    private val osmMem = HashMap<String, List<Guess>>()
    private val mutex = Mutex()
    private const val UA = "MirrorMe/0.4 (personal Android app; github.com/sizblue1/mirrorme)"

    /** 마지막 카카오 오류 (설정 화면에 보여 주기용). */
    @Volatile var lastKakaoError: String? = null
        private set

    private fun key(lat: Double, lng: Double) = String.format(Locale.US, "%.4f,%.4f", lat, lng)

    fun clear(c: Context) {
        kakaoMem.clear(); osmMem.clear(); lastKakaoError = null
        c.getSharedPreferences("osm_guess", Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** 이미 찾아 둔 후보 (네트워크를 쓰지 않음). */
    fun cached(c: Context, lat: Double, lng: Double, overnight: Boolean): List<Guess>? {
        val k = key(lat, lng)
        val raw = if (Prefs.kakaoKey(c).isNotBlank()) kakaoMem[k] ?: osmMem[k] else osmMem[k] ?: readOsm(c, k)
        return raw?.let { rank(it, overnight) }
    }

    suspend fun guesses(c: Context, lat: Double, lng: Double, overnight: Boolean): List<Guess> = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!Prefs.guessOn(c)) return@withContext emptyList()
            val k = key(lat, lng)
            val apiKey = Prefs.kakaoKey(c)

            if (apiKey.isNotBlank()) {
                kakaoMem[k]?.let { return@withContext rank(it, overnight) }
                try {
                    val r = kakao(apiKey, lat, lng)
                    lastKakaoError = null
                    kakaoMem[k] = r
                    if (r.isNotEmpty()) return@withContext rank(r, overnight)
                } catch (e: KakaoKeyException) {
                    lastKakaoError = e.message
                } catch (_: Exception) {
                    // 네트워크 문제: 아래 OpenStreetMap으로 넘어간다
                }
            }

            (osmMem[k] ?: readOsm(c, k))?.let { osmMem[k] = it; return@withContext rank(it, overnight) }
            try {
                val r = osm(lat, lng)
                osmMem[k] = r
                writeOsm(c, k, r)
                rank(r, overnight)
            } catch (_: Exception) {
                emptyList() // 저장하지 않으므로 다음에 다시 시도
            }
        }
    }

    // ───────────── 순위 ─────────────

    private val lowPriority = mapOf(
        "주차장" to 150, "주유소" to 100, "충전소" to 100, "중개업소" to 200, "은행" to 60,
        "편의점" to 50, "약국" to 40, "ATM" to 150, "공중화장실" to 150, "버스정류장" to 150,
    )
    private val lodging = listOf("숙박", "펜션", "호텔", "모텔", "캠핑", "리조트", "게스트하우스", "민박", "글램핑")

    private fun rank(list: List<Guess>, overnight: Boolean): List<Guess> =
        list.distinctBy { it.name }
            .sortedBy { g ->
                var score = g.distanceM
                lowPriority.forEach { (word, p) -> if (g.category.contains(word)) score += p }
                if (overnight && lodging.any { g.category.contains(it) || g.name.contains(it) }) score -= 250
                if (g.category.contains("관광") || g.category.contains("해수욕장") || g.category.contains("해변")) score -= 40
                score
            }
            .take(6)

    // ───────────── 카카오 ─────────────

    // 카테고리 코드와 검색 반경(m). 관광명소는 넓은 곳(해수욕장, 공원)이 많아 반경을 크게 잡는다.
    private val KAKAO_CATS = listOf(
        "AT4" to 1000, "AD5" to 300, "FD6" to 150, "CE7" to 150, "MT1" to 300, "CT1" to 300,
        "HP8" to 200, "SC4" to 300, "AC5" to 150, "PO3" to 300, "SW8" to 300, "CS2" to 120,
        "PM9" to 120, "BK9" to 120, "OL7" to 150, "PK6" to 150,
    )

    private suspend fun kakao(apiKey: String, lat: Double, lng: Double): List<Guess> = coroutineScope {
        KAKAO_CATS.map { (code, radius) ->
            async(Dispatchers.IO) {
                val url = "https://dapi.kakao.com/v2/local/search/category.json" +
                    "?category_group_code=$code&x=$lng&y=$lat&radius=$radius&sort=distance&size=3"
                val body = get(url, mapOf("Authorization" to "KakaoAK $apiKey"), kakao = true)
                val docs = JSONObject(body).optJSONArray("documents") ?: JSONArray()
                (0 until docs.length()).map { i ->
                    val d = docs.getJSONObject(i)
                    val cat = d.optString("category_name").substringAfterLast(" > ")
                        .ifBlank { d.optString("category_group_name") }
                    Guess(
                        name = d.optString("place_name"),
                        category = "${d.optString("category_group_name")} · $cat".trim(' ', '·'),
                        distanceM = d.optString("distance").toIntOrNull() ?: radius,
                        source = "카카오맵",
                        url = d.optString("place_url").ifBlank { null },
                    )
                }
            }
        }.awaitAll().flatten().filter { it.name.isNotBlank() }
    }

    // ───────────── OpenStreetMap ─────────────

    private suspend fun osm(lat: Double, lng: Double): List<Guess> {
        val out = mutableListOf<Guess>()

        // 1) 이 좌표가 속한 장소 (해수욕장, 공원처럼 넓은 곳도 잡힌다)
        runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&namedetails=1" +
                "&accept-language=ko&lat=$lat&lon=$lng"
            val o = JSONObject(get(url))
            val nd = o.optJSONObject("namedetails")
            val name = nd?.optString("name:ko")?.ifBlank { null } ?: o.optString("name")
            if (name.isNotBlank()) {
                val plat = o.optString("lat").toDoubleOrNull() ?: lat
                val plng = o.optString("lon").toDoubleOrNull() ?: lng
                out += Guess(
                    name, osmLabel(o.optString("category"), o.optString("type")),
                    distanceM(lat, lng, plat, plng).toInt(), "OpenStreetMap",
                    "https://www.openstreetmap.org/${o.optString("osm_type")}/${o.optString("osm_id")}",
                )
            }
        }
        delay(1100) // Nominatim 이용 정책: 초당 1회

        // 2) 반경 200m 안의 이름 있는 장소들
        val q = """
            [out:json][timeout:15];
            nwr(around:200,$lat,$lng)[name][~"^(amenity|shop|tourism|leisure|natural|historic|office|healthcare|railway|aeroway|craft)$"~"."];
            out center 40;
        """.trimIndent()
        val body = post("https://overpass-api.de/api/interpreter", "data=" + URLEncoder.encode(q, "UTF-8"))
        val els = JSONObject(body).optJSONArray("elements") ?: JSONArray()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val tags = e.optJSONObject("tags") ?: continue
            val name = tags.optString("name:ko").ifBlank { tags.optString("name") }
            if (name.isBlank()) continue
            val c = e.optJSONObject("center")
            val plat = c?.optDouble("lat") ?: e.optDouble("lat", lat)
            val plng = c?.optDouble("lon") ?: e.optDouble("lon", lng)
            val kv = listOf("tourism", "amenity", "shop", "leisure", "natural", "historic", "healthcare",
                "office", "railway", "aeroway", "craft").firstOrNull { tags.has(it) }
            out += Guess(
                name, osmLabel(kv ?: "", kv?.let { tags.optString(it) } ?: ""),
                distanceM(lat, lng, plat, plng).toInt(), "OpenStreetMap",
                "https://www.openstreetmap.org/${e.optString("type")}/${e.optLong("id")}",
            )
        }
        return out
    }

    private val OSM_KO = mapOf(
        "cafe" to "카페", "restaurant" to "음식점", "fast_food" to "패스트푸드", "bar" to "술집", "pub" to "술집",
        "beach" to "해변", "beach_resort" to "해수욕장", "park" to "공원", "camp_site" to "캠핑장",
        "caravan_site" to "캠핑장", "hotel" to "호텔", "motel" to "모텔", "guest_house" to "펜션·민박",
        "hostel" to "게스트하우스", "chalet" to "펜션", "attraction" to "관광명소", "viewpoint" to "전망대",
        "museum" to "박물관", "supermarket" to "마트", "convenience" to "편의점", "mall" to "쇼핑몰",
        "department_store" to "백화점", "hospital" to "병원", "clinic" to "병원", "pharmacy" to "약국",
        "school" to "학교", "university" to "대학교", "parking" to "주차장", "fuel" to "주유소",
        "bank" to "은행", "place_of_worship" to "종교시설", "station" to "역", "sand" to "모래언덕·사구",
        "dune" to "사구", "wetland" to "갯벌·습지", "peak" to "산", "golf_course" to "골프장",
        "sports_centre" to "체육시설", "fitness_centre" to "헬스장", "townhall" to "관공서",
        "post_office" to "우체국", "cinema" to "영화관", "library" to "도서관", "marketplace" to "시장",
        "charging_station" to "충전소", "toilets" to "공중화장실", "bus_station" to "버스터미널",
    )

    private fun osmLabel(cat: String, type: String) = OSM_KO[type] ?: OSM_KO[cat] ?: type.ifBlank { cat }

    // ───────────── 기기 저장 (OpenStreetMap 결과만) ─────────────

    private fun readOsm(c: Context, k: String): List<Guess>? {
        val s = c.getSharedPreferences("osm_guess", Context.MODE_PRIVATE).getString(k, null) ?: return null
        return runCatching {
            val a = JSONArray(s)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Guess(o.getString("n"), o.getString("c"), o.getInt("d"), "OpenStreetMap", o.optString("u").ifBlank { null })
            }
        }.getOrNull()
    }

    private fun writeOsm(c: Context, k: String, list: List<Guess>) {
        val a = JSONArray()
        list.forEach { g -> a.put(JSONObject().put("n", g.name).put("c", g.category).put("d", g.distanceM).put("u", g.url ?: "")) }
        c.getSharedPreferences("osm_guess", Context.MODE_PRIVATE).edit().putString(k, a.toString()).apply()
    }

    // ───────────── HTTP ─────────────

    private fun get(url: String, headers: Map<String, String> = emptyMap(), kakao: Boolean = false): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", UA)
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                if (kakao && (code == 401 || code == 403)) {
                    throw KakaoKeyException(
                        if (err.contains("disabled", true) || err.contains("NotAuthorizedError", true))
                            "카카오맵 사용 설정이 꺼져 있어요 (앱 관리 > 카카오맵 > 사용 설정 ON)"
                        else "카카오 REST API 키를 확인해 주세요 (오류 $code)"
                    )
                }
                throw IOException("HTTP $code")
            }
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }

    private fun post(url: String, form: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        try {
            conn.outputStream.use { it.write(form.toByteArray()) }
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }
}
