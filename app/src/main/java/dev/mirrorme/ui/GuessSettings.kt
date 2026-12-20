package dev.mirrorme.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mirrorme.Prefs
import dev.mirrorme.analysis.PlaceGuesser

/** 설정 탭: 장소 이름 추정 (카카오맵 키 입력). */
@Composable
fun GuessSettings() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Prefs.guessOn(context)) }
    var saved by remember { mutableStateOf(Prefs.kakaoKey(context)) }
    var input by remember { mutableStateOf(saved) }
    var note by remember { mutableStateOf<String?>(null) }

    Column {
        SectionTitle("장소 이름 추정")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("지도 서비스로 장소 이름 추정", fontWeight = FontWeight.SemiBold)
                Text("\"장소 14\" 대신 근처 장소 이름(예: 몽산포해수욕장)을 보여 줘요",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = on, onCheckedChange = { on = it; Prefs.setGuessOn(context, it) })
        }

        Text(
            when {
                !on -> "꺼져 있어요."
                saved.isBlank() -> "지금은 OpenStreetMap으로 추정해요. 해수욕장·공원·큰 건물은 잘 찾지만, 작은 식당이나 카페는 잘 안 잡혀요. " +
                    "카카오 키를 넣으면 훨씬 정확해져요."
                PlaceGuesser.lastKakaoError != null -> "카카오맵 오류: ${PlaceGuesser.lastKakaoError}"
                else -> "카카오맵으로 추정하고 있어요."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (on && saved.isNotBlank() && PlaceGuesser.lastKakaoError != null) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )

        OutlinedTextField(
            value = input,
            onValueChange = { input = it.trim().take(64) },
            label = { Text("카카오 REST API 키 (선택)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = input != saved, onClick = {
                Prefs.setKakaoKey(context, input)
                saved = input
                PlaceGuesser.clear(context)
                note = if (input.isBlank()) "키를 지웠어요. OpenStreetMap으로 추정해요." else "저장했어요. 장소 탭을 열면 다시 추정해요."
            }) { Text("키 저장") }
            OutlinedButton(onClick = {
                PlaceGuesser.clear(context)
                note = "추정 결과를 비웠어요. 장소 탭을 열면 다시 찾아요."
            }) { Text("다시 추정") }
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }

        Text(
            "카카오 키 받는 법 (무료, 5분)\n" +
                "1. developers.kakao.com 에 카카오 계정으로 로그인\n" +
                "2. 내 애플리케이션 → 애플리케이션 추가하기 (이름 아무거나, 예: 미러미)\n" +
                "3. 앱 관리 → 카카오맵 → 사용 설정 상태를 ON\n" +
                "4. 앱 키에서 'REST API 키'를 복사해 위 칸에 붙여 넣기",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 12.dp),
        )
        TextButton(onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://developers.kakao.com/console/app"))) }
        }) { Text("카카오 개발자 사이트 열기") }
    }
}
