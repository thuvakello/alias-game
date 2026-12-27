package com.example.aliasparty

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

enum class WordCategory(val title: String) {
    PLACES("Места"),
    NAMES("Имена"),
    OBJECTS("Предметы"),
    CONCEPTS("Понятие")
}

data class WordItem(
    val text: String,
    val category: WordCategory,
    val isHard: Boolean
)

enum class GameMode(val title: String) {
    TEAMS("Команды"),
    FREE_FOR_ALL("Каждый сам за себя")
}

enum class Difficulty(val title: String) {
    EASY("Простые"),
    ALL("Все слова")
}

data class PlayerOrTeam(val name: String, val score: Int = 0)

data class GameHistoryRecord(
    val id: Long,
    val date: String,
    val mode: String,
    val difficulty: String,
    val targetScore: Int,
    val results: List<PlayerOrTeam>
)

object HistoryStorage {
    private const val PREFS_NAME = "alias_game_history_prefs"
    private const val KEY_HISTORY = "history_json"

    fun loadHistory(context: Context): List<GameHistoryRecord> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<GameHistoryRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val resArr = obj.getJSONArray("results")
                val players = mutableListOf<PlayerOrTeam>()
                for (j in 0 until resArr.length()) {
                    val pObj = resArr.getJSONObject(j)
                    players.add(PlayerOrTeam(pObj.getString("name"), pObj.getInt("score")))
                }
                list.add(
                    GameHistoryRecord(
                        id = obj.getLong("id"),
                        date = obj.getString("date"),
                        mode = obj.getString("mode"),
                        difficulty = obj.getString("difficulty"),
                        targetScore = obj.getInt("targetScore"),
                        results = players
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveRecord(context: Context, record: GameHistoryRecord): List<GameHistoryRecord> {
        val updated = listOf(record) + loadHistory(context)
        saveAll(context, updated)
        return updated
    }

    fun deleteRecord(context: Context, id: Long): List<GameHistoryRecord> {
        val updated = loadHistory(context).filterNot { it.id == id }
        saveAll(context, updated)
        return updated
    }

    fun clearAll(context: Context): List<GameHistoryRecord> {
        saveAll(context, emptyList())
        return emptyList()
    }

    private fun saveAll(context: Context, list: List<GameHistoryRecord>) {
        val arr = JSONArray()
        list.forEach { rec ->
            val obj = JSONObject()
            obj.put("id", rec.id)
            obj.put("date", rec.date)
            obj.put("mode", rec.mode)
            obj.put("difficulty", rec.difficulty)
            obj.put("targetScore", rec.targetScore)
            val resArr = JSONArray()
            rec.results.forEach { p ->
                val pObj = JSONObject()
                pObj.put("name", p.name)
                pObj.put("score", p.score)
                resArr.put(pObj)
            }
            obj.put("results", resArr)
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY, arr.toString())
            .apply()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loadedWords = loadWordsFromXlsx(this)
        val prefs = getSharedPreferences("alias_game_history_prefs", Context.MODE_PRIVATE)
        setContent {
            var isDarkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", false)) }
            MaterialTheme(
                colorScheme = if (isDarkTheme) darkColorScheme() else lightColorScheme()
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AliasApp(
                        allWords = loadedWords,
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = {
                            isDarkTheme = !isDarkTheme
                            prefs.edit().putBoolean("dark_theme", isDarkTheme).apply()
                        }
                    )
                }
            }
        }
    }

    private fun loadWordsFromXlsx(context: Context): List<WordItem> {
        val result = mutableListOf<WordItem>()
        try {
            var sharedStringsBytes: ByteArray? = null
            val sheetsBytes = mutableListOf<ByteArray>()

            context.assets.open("words.xlsx").use { raw ->
                ZipInputStream(raw).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        when {
                            name == "xl/sharedStrings.xml" -> sharedStringsBytes = zip.readBytes()
                            name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                                sheetsBytes.add(zip.readBytes())
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }

            val factory = DocumentBuilderFactory.newInstance()
            val sharedStrings = mutableListOf<String>()

            sharedStringsBytes?.let { bytes ->
                val doc = factory.newDocumentBuilder().parse(bytes.inputStream())
                val siNodes = doc.getElementsByTagName("si")
                for (i in 0 until siNodes.length) {
                    sharedStrings.add(siNodes.item(i).textContent.trim())
                }
            }

            val mapping = mapOf(
                'A' to (WordCategory.PLACES to false),
                'B' to (WordCategory.NAMES to false),
                'C' to (WordCategory.OBJECTS to false),
                'D' to (WordCategory.CONCEPTS to false),
                'E' to (WordCategory.PLACES to true),
                'F' to (WordCategory.NAMES to true),
                'G' to (WordCategory.OBJECTS to true),
                'H' to (WordCategory.CONCEPTS to true)
            )

            for (bytes in sheetsBytes) {
                val doc = factory.newDocumentBuilder().parse(bytes.inputStream())
                val rows = doc.getElementsByTagName("row")
                for (r in 2 until rows.length) {
                    val rowEl = rows.item(r) as? Element ?: continue
                    val cells = rowEl.getElementsByTagName("c")
                    for (c in 0 until cells.length) {
                        val cellEl = cells.item(c) as? Element ?: continue
                        val ref = cellEl.getAttribute("r")
                        val colChar = ref.firstOrNull { it.isLetter() } ?: continue
                        val meta = mapping[colChar] ?: continue
                        val type = cellEl.getAttribute("t")
                        val word = when (type) {
                            "s" -> {
                                val idx = cellEl.getElementsByTagName("v").item(0)?.textContent?.trim()?.toIntOrNull()
                                idx?.let { sharedStrings.getOrNull(it) } ?: ""
                            }
                            "inlineStr" -> cellEl.getElementsByTagName("is").item(0)?.textContent?.trim() ?: ""
                            else -> cellEl.getElementsByTagName("v").item(0)?.textContent?.trim()
                                ?: cellEl.textContent.trim()
                        }
                        if (
                            word.isNotBlank() &&
                            word != "театр" &&
                            !word.startsWith("Место") &&
                            !word.startsWith("Имя") &&
                            !word.startsWith("Предмет") &&
                            !word.startsWith("Понятие")
                        ) {
                            result.add(WordItem(word, meta.first, meta.second))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            return listOf(WordItem("Ошибка чтения: ${e.message}", WordCategory.CONCEPTS, false))
        }
        return result.ifEmpty {
            listOf(WordItem("Слова не распознаны в words.xlsx", WordCategory.CONCEPTS, false))
        }
    }
}
@Composable
fun AliasApp(
    allWords: List<WordItem>,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
) {
    val context = LocalContext.current
    var screen by remember { mutableStateOf("SETUP") }
    var gameMode by remember { mutableStateOf(GameMode.TEAMS) }
    var difficulty by remember { mutableStateOf(Difficulty.EASY) }
    var selectedCategories by remember { mutableStateOf(WordCategory.values().toSet()) }
    var roundSeconds by remember { mutableIntStateOf(60) }
    var targetScore by remember { mutableIntStateOf(30) }
    var penaltyForSkip by remember { mutableStateOf(true) }

    var participants by remember {
        mutableStateOf(listOf(PlayerOrTeam("Команда 1"), PlayerOrTeam("Команда 2")))
    }
    var currentTurnIndex by remember { mutableIntStateOf(0) }
    var deck by remember { mutableStateOf(emptyList<WordItem>()) }
    var deckIndex by remember { mutableIntStateOf(0) }
    var roundAnswers by remember { mutableStateOf(emptyList<Pair<WordItem, Boolean>>()) }

    var historyList by remember { mutableStateOf(HistoryStorage.loadHistory(context)) }
    var isCurrentGameSaved by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }

    fun prepareDeck() {
        deck = allWords.filter { item ->
            val diffOk = difficulty == Difficulty.ALL || !item.isHard
            val catOk = item.category in selectedCategories
            diffOk && catOk
        }.shuffled()
        deckIndex = 0
    }

    fun saveCurrentGameToHistory() {
        if (isCurrentGameSaved) return
        val sdf = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
        val record = GameHistoryRecord(
            id = System.currentTimeMillis(),
            date = sdf.format(Date()),
            mode = gameMode.title,
            difficulty = difficulty.title,
            targetScore = targetScore,
            results = participants.sortedByDescending { it.score }
        )
        historyList = HistoryStorage.saveRecord(context, record)
        isCurrentGameSaved = true
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Выйти в настройки?") },
            text = { Text("Текущий прогресс раунда или несохранённой игры будет потерян.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitDialog = false
                        screen = "SETUP"
                    }
                ) {
                    Text("Выйти")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("Остаться")
                }
            }
        )
    }

    when (screen) {
        "SETUP" -> SetupScreen(
            totalWordsLoaded = allWords.size,
            historyCount = historyList.size,
            isDarkTheme = isDarkTheme,
            onToggleTheme = onToggleTheme,
            onOpenHistory = {
                historyList = HistoryStorage.loadHistory(context)
                screen = "HISTORY"
            },
            gameMode = gameMode,
            onModeChange = {
                gameMode = it
                participants = if (it == GameMode.TEAMS) {
                    listOf(PlayerOrTeam("Команда 1"), PlayerOrTeam("Команда 2"))
                } else {
                    listOf(PlayerOrTeam("Игрок 1"), PlayerOrTeam("Игрок 2"), PlayerOrTeam("Игрок 3"))
                }
            },
            difficulty = difficulty,
            onDifficultyChange = { difficulty = it },
            selectedCategories = selectedCategories,
            onToggleCategory = { cat ->
                if (cat in selectedCategories && selectedCategories.size > 1) {
                    selectedCategories = selectedCategories - cat
                } else {
                    selectedCategories = selectedCategories + cat
                }
            },
            roundSeconds = roundSeconds,
            onRoundSecondsChange = { roundSeconds = it },
            targetScore = targetScore,
            onTargetScoreChange = { targetScore = it },
            penaltyForSkip = penaltyForSkip,
            onPenaltyChange = { penaltyForSkip = it },
            participants = participants,
            onParticipantsChange = { participants = it },
            onStartGame = {
                participants = participants.map { it.copy(score = 0) }
                isCurrentGameSaved = false
                prepareDeck()
                currentTurnIndex = 0
                screen = "READY"
            }
        )

        "HISTORY" -> {
            BackHandler { screen = "SETUP" }
            HistoryScreen(
                records = historyList,
                onBack = { screen = "SETUP" },
                onDeleteRecord = { id ->
                    historyList = HistoryStorage.deleteRecord(context, id)
                },
                onClearAll = {
                    historyList = HistoryStorage.clearAll(context)
                }
            )
        }

        "READY" -> {
            val hasPoints = participants.any { it.score > 0 }
            val handleBack = {
                if (hasPoints && !isCurrentGameSaved) {
                    showExitDialog = true
                } else {
                    screen = "SETUP"
                }
            }
            BackHandler { handleBack() }

            val active = participants[currentTurnIndex]
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = handleBack) {
                        Text("← Настройки")
                    }
                    if (hasPoints) {
                        TextButton(onClick = { screen = "WINNER" }) {
                            Text("Завершить игру")
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Счёт игры", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    participants.forEach {
                        Text("${it.name}: ${it.score} / $targetScore", fontSize = 18.sp)
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (gameMode == GameMode.TEAMS) "Ход команды:" else "Объясняет игрок:",
                        fontSize = 18.sp
                    )
                    Text(
                        text = active.name,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    if (gameMode == GameMode.FREE_FOR_ALL) {
                        Text(
                            "Угадывать могут все остальные игроки!",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                Button(
                    onClick = {
                        roundAnswers = emptyList()
                        screen = "PLAYING"
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) {
                    Text("Начать раунд ($roundSeconds сек)", fontSize = 18.sp)
                }
            }
        }
        "PLAYING" -> {
            BackHandler { showExitDialog = true }
            if (deck.isEmpty()) prepareDeck()
            val currentWord = deck[deckIndex % deck.size]
            PlayingScreen(
                word = currentWord,
                initialSeconds = roundSeconds,
                forcePause = showExitDialog,
                onBackClick = { showExitDialog = true },
                onGuessed = {
                    playGuessedSound()
                    roundAnswers = roundAnswers + (currentWord to true)
                    deckIndex++
                },
                onSkip = {
                    playSkipSound()
                    roundAnswers = roundAnswers + (currentWord to false)
                    deckIndex++
                },
                onTimeUp = {
                    triggerEndRoundFeedback(context)
                    screen = "ROUND_SUMMARY"
                }
            )
        }

        "ROUND_SUMMARY" -> {
            BackHandler { screen = "READY" }
            var editableAnswers by remember(roundAnswers) { mutableStateOf(roundAnswers) }
            val penaltyValue = if (penaltyForSkip) -1 else 0
            val delta: Int = editableAnswers.fold(0) { acc, (_, ok) -> acc + (if (ok) 1 else penaltyValue) }

            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { screen = "READY" }) {
                        Text("← Отменить раунд")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Итоги раунда (${participants[currentTurnIndex].name}): ${if (delta >= 0) "+$delta" else "$delta"}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text("Нажмите на слово, чтобы изменить статус:", fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))

                LazyColumn(modifier = Modifier.weight(1f)) {
                    itemsIndexed(editableAnswers) { idx, (word, guessed) ->
                        Card(
                            onClick = {
                                val updated = editableAnswers.toMutableList()
                                updated[idx] = word to !guessed
                                editableAnswers = updated
                            },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(word.text, fontSize = 18.sp)
                                Text(
                                    if (guessed) "+1 Угадано" else if (penaltyForSkip) "-1 Пропуск" else "0 Пропуск",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val updatedList = participants.toMutableList()
                        val cur = updatedList[currentTurnIndex]
                        updatedList[currentTurnIndex] = cur.copy(score = (cur.score + delta.toInt()).coerceAtLeast(0))
                        participants = updatedList

                        val winner = participants.firstOrNull { it.score >= targetScore }
                        if (winner != null && currentTurnIndex == participants.lastIndex) {
                            screen = "WINNER"
                        } else {
                            currentTurnIndex = (currentTurnIndex + 1) % participants.size
                            screen = "READY"
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    Text("Продолжить", fontSize = 18.sp)
                }
            }
        }

        "WINNER" -> {
            BackHandler { screen = "SETUP" }
            val sorted = participants.sortedByDescending { it.score }
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    OutlinedButton(onClick = { screen = "SETUP" }) {
                        Text("← В настройки")
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Победитель!", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        sorted.first().name,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                    sorted.forEachIndexed { index, player ->
                        val medal = if (index == 0) "🏆 " else ""
                        Text("$medal${player.name}: ${player.score} очков", fontSize = 20.sp)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { saveCurrentGameToHistory() },
                        enabled = !isCurrentGameSaved,
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text(
                            if (isCurrentGameSaved) "✓ Сохранено в историю" else "Сохранить счёт в историю",
                            fontSize = 17.sp
                        )
                    }
                    Button(
                        onClick = { screen = "SETUP" },
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text("Новая игра", fontSize = 18.sp)
                    }
                }
            }
        }
    }
}
@Composable
fun SetupScreen(
    totalWordsLoaded: Int,
    historyCount: Int,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenHistory: () -> Unit,
    gameMode: GameMode,
    onModeChange: (GameMode) -> Unit,
    difficulty: Difficulty,
    onDifficultyChange: (Difficulty) -> Unit,
    selectedCategories: Set<WordCategory>,
    onToggleCategory: (WordCategory) -> Unit,
    roundSeconds: Int,
    onRoundSecondsChange: (Int) -> Unit,
    targetScore: Int,
    onTargetScoreChange: (Int) -> Unit,
    penaltyForSkip: Boolean,
    onPenaltyChange: (Boolean) -> Unit,
    participants: List<PlayerOrTeam>,
    onParticipantsChange: (List<PlayerOrTeam>) -> Unit,
    onStartGame: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Настройки игры", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Слов в словаре: $totalWordsLoaded", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onToggleTheme) {
                        Text(if (isDarkTheme) "☀️" else "🌙", fontSize = 16.sp)
                    }
                    OutlinedButton(onClick = onOpenHistory) {
                        Text("История ($historyCount)")
                    }
                }
            }
        }

        item {
            Text("Режим игры", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameMode.values().forEach { mode ->
                    FilterChip(
                        selected = gameMode == mode,
                        onClick = { onModeChange(mode) },
                        label = { Text(mode.title) }
                    )
                }
            }
        }

        item {
            Text("Сложность словаря", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Difficulty.values().forEach { diff ->
                    FilterChip(
                        selected = difficulty == diff,
                        onClick = { onDifficultyChange(diff) },
                        label = { Text(diff.title) }
                    )
                }
            }
        }

        item {
            Text("Категории слов", fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WordCategory.values().take(2).forEach { cat ->
                    FilterChip(
                        selected = cat in selectedCategories,
                        onClick = { onToggleCategory(cat) },
                        label = { Text(cat.title) }
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WordCategory.values().drop(2).forEach { cat ->
                    FilterChip(
                        selected = cat in selectedCategories,
                        onClick = { onToggleCategory(cat) },
                        label = { Text(cat.title) }
                    )
                }
            }
        }

        item {
            Text("Время раунда (сек)", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 45, 60, 90).forEach { sec ->
                    FilterChip(
                        selected = roundSeconds == sec,
                        onClick = { onRoundSecondsChange(sec) },
                        label = { Text("$sec") }
                    )
                }
            }
        }

        item {
            Text("Очков для победы: $targetScore", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(20, 30, 50, 75).forEach { pts ->
                    FilterChip(
                        selected = targetScore == pts,
                        onClick = { onTargetScoreChange(pts) },
                        label = { Text("$pts") }
                    )
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = penaltyForSkip, onCheckedChange = onPenaltyChange)
                Text("Штраф -1 балл за пропуск слова")
            }
        }

        item {
            Text(
                if (gameMode == GameMode.TEAMS) "Команды:" else "Игроки:",
                fontWeight = FontWeight.SemiBold
            )
        }

        itemsIndexed(participants) { idx, item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = item.name,
                    onValueChange = { newName ->
                        val copy = participants.toMutableList()
                        copy[idx] = item.copy(name = newName)
                        onParticipantsChange(copy)
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                if (participants.size > 2) {
                    TextButton(onClick = {
                        onParticipantsChange(participants.filterIndexed { i, _ -> i != idx })
                    }) { Text("✕") }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val prefix = if (gameMode == GameMode.TEAMS) "Команда" else "Игрок"
                    onParticipantsChange(participants + PlayerOrTeam("$prefix ${participants.size + 1}"))
                }) {
                    Text("+ Добавить")
                }
                Button(
                    onClick = onStartGame,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Начать игру")
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(
    records: List<GameHistoryRecord>,
    onBack: () -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onClearAll: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onBack) {
                Text("← Назад")
            }
            if (records.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("Очистить всё", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("История игр", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        if (records.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "История пока пуста.\nЗавершите партию и нажмите «Сохранить счёт в историю».",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(records, key = { it.id }) { rec ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(rec.date, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                TextButton(onClick = { onDeleteRecord(rec.id) }) {
                                    Text("Удалить", fontSize = 13.sp)
                                }
                            }
                            Text(
                                "Режим: ${rec.mode} • ${rec.difficulty} (до ${rec.targetScore} очков)",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.height(6.dp))
                            rec.results.forEachIndexed { idx, p ->
                                val prefix = if (idx == 0) "🏆 " else "   "
                                Text("$prefix${p.name}: ${p.score} очков", fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlayingScreen(
    word: WordItem,
    initialSeconds: Int,
    forcePause: Boolean = false,
    onBackClick: () -> Unit,
    onGuessed: () -> Unit,
    onSkip: () -> Unit,
    onTimeUp: () -> Unit
) {
    var timeLeft by remember(initialSeconds) { mutableIntStateOf(initialSeconds) }
    var userPaused by remember { mutableStateOf(false) }
    val effectivePaused = userPaused || forcePause
    val currentOnTimeUp by rememberUpdatedState(onTimeUp)

    LaunchedEffect(initialSeconds) {
        timeLeft = initialSeconds
    }

    LaunchedEffect(effectivePaused) {
        while (timeLeft > 0 && !effectivePaused) {
            delay(1000L)
            if (!effectivePaused) {
                timeLeft--
                if (timeLeft in 1..5) {
                    playTickSound()
                }
                if (timeLeft == 0) {
                    currentOnTimeUp()
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onBackClick) {
                Text("← Выйти")
            }
            OutlinedButton(onClick = { userPaused = !userPaused }) {
                Text(if (effectivePaused) "▶ Далее" else "⏸ Пауза", fontSize = 15.sp)
            }
        }

        Text(
            text = if (effectivePaused) "ПАУЗА ($timeLeft сек)" else "Осталось: $timeLeft сек",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                effectivePaused -> MaterialTheme.colorScheme.tertiary
                timeLeft <= 5 -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
        )

        Card(
            modifier = Modifier.fillMaxWidth().height(220.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (effectivePaused) {
                    Text(
                        text = "ИГРА НА ПАУЗЕ",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Слово скрыто, чтобы никто не подглядел",
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.secondary
                    )
                } else {
                    Text(
                        text = word.category.title.uppercase(),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = word.text,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedButton(
                onClick = onSkip,
                enabled = !effectivePaused,
                modifier = Modifier.weight(1f).height(64.dp)
            ) {
                Text("Пропустить", fontSize = 18.sp, maxLines = 1, softWrap = false)
            }
            Button(
                onClick = onGuessed,
                enabled = !effectivePaused,
                modifier = Modifier.weight(1f).height(64.dp)
            ) {
                Text("Угадано!", fontSize = 18.sp)
            }
        }
    }
}

private fun playTickSound() {
    try {
        ToneGenerator(AudioManager.STREAM_ALARM, 70).startTone(ToneGenerator.TONE_PROP_BEEP, 80)
    } catch (_: Exception) { }
}

private fun playGuessedSound() {
    try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 85).startTone(ToneGenerator.TONE_PROP_ACK, 150)
    } catch (_: Exception) { }
}

private fun playSkipSound() {
    try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 85).startTone(ToneGenerator.TONE_PROP_NACK, 180)
    } catch (_: Exception) { }
}

private fun triggerEndRoundFeedback(context: Context) {
    try {
        ToneGenerator(AudioManager.STREAM_ALARM, 100).startTone(ToneGenerator.TONE_PROP_BEEP2, 500)
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vibrator?.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
    } catch (_: Exception) { }
}
