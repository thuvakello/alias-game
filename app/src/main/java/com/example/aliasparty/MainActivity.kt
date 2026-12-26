package com.example.aliasparty

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import org.w3c.dom.Element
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loadedWords = loadWordsFromXlsx(this)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AliasApp(allWords = loadedWords)
                }
            }
        }
    }

    private fun loadWordsFromXlsx(context: Context): List<WordItem> {
        val result = mutableListOf<WordItem>()
        try {
            val sharedStrings = mutableListOf<String>()
            var sheetBytes: ByteArray? = null

            context.assets.open("words.xlsx").use { raw ->
                ZipInputStream(raw).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        when (entry.name) {
                            "xl/sharedStrings.xml" -> {
                                val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip)
                                val siNodes = doc.getElementsByTagName("si")
                                for (i in 0 until siNodes.length) {
                                    sharedStrings.add(siNodes.item(i).textContent.trim())
                                }
                            }
                            "xl/worksheets/sheet1.xml" -> {
                                sheetBytes = zip.readBytes()
                            }
                        }
                        entry = zip.nextEntry
                    }
                }
            }

            val bytes = sheetBytes ?: return emptyList()
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(bytes.inputStream())
            val rows = doc.getElementsByTagName("row")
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

            for (r in 2 until rows.length) {
                val rowEl = rows.item(r) as? Element ?: continue
                val cells = rowEl.getElementsByTagName("c")
                for (c in 0 until cells.length) {
                    val cellEl = cells.item(c) as? Element ?: continue
                    val ref = cellEl.getAttribute("r")
                    val colChar = ref.firstOrNull { it.isLetter() } ?: continue
                    val meta = mapping[colChar] ?: continue
                    val type = cellEl.getAttribute("t")
                    val vText = cellEl.getElementsByTagName("v").item(0)?.textContent?.trim() ?: ""
                    val word = if (type == "s") {
                        vText.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                    } else {
                        cellEl.textContent.trim()
                    }
                    if (word.isNotBlank() && word != "театр") {
                        result.add(WordItem(word, meta.first, meta.second))
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return result.ifEmpty {
            listOf(WordItem("Файл words.xlsx не найден или пуст", WordCategory.CONCEPTS, false))
        }
    }
}

@Composable
fun AliasApp(allWords: List<WordItem>) {
    var screen by remember { mutableStateOf("SETUP") }
    var gameMode by remember { mutableStateOf(GameMode.TEAMS) }
    var difficulty by remember { mutableStateOf(Difficulty.EASY) }
    var selectedCategories by remember { mutableStateOf(WordCategory.values().toSet()) }
    var roundSeconds by remember { mutableStateOf(60) }
    var targetScore by remember { mutableStateOf(30) }
    var penaltyForSkip by remember { mutableStateOf(true) }

    var participants by remember {
        mutableStateOf(listOf(PlayerOrTeam("Команда 1"), PlayerOrTeam("Команда 2")))
    }
    var currentTurnIndex by remember { mutableStateOf(0) }
    var deck by remember { mutableStateOf(emptyList<WordItem>()) }
    var deckIndex by remember { mutableStateOf(0) }
    var roundAnswers by remember { mutableStateOf(emptyList<Pair<WordItem, Boolean>>()) }

    val context = LocalContext.current

    fun prepareDeck() {
        deck = allWords.filter { item ->
            val diffOk = difficulty == Difficulty.ALL || !item.isHard
            val catOk = item.category in selectedCategories
            diffOk && catOk
        }.shuffled()
        deckIndex = 0
    }
    when (screen) {
        "SETUP" -> SetupScreen(
            totalWordsLoaded = allWords.size,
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
                prepareDeck()
                currentTurnIndex = 0
                screen = "READY"
            }
        )

        "READY" -> {
            val active = participants[currentTurnIndex]
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Счёт игры", style = MaterialTheme.typography.headlineSmall)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
            if (deck.isEmpty()) prepareDeck()
            val currentWord = deck[deckIndex % deck.size]
            PlayingScreen(
                word = currentWord,
                initialSeconds = roundSeconds,
                onGuessed = {
                    roundAnswers = roundAnswers + (currentWord to true)
                    deckIndex++
                },
                onSkip = {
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
            var editableAnswers by remember { mutableStateOf(roundAnswers) }
            val delta = editableAnswers.sumOf { (_, ok) -> if (ok) 1 else if (penaltyForSkip) -1 else 0 }

            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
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
            val sorted = participants.sortedByDescending { it.score }
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Победитель!", style = MaterialTheme.typography.headlineMedium)
                Text(
                    sorted.first().name,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                sorted.forEach {
                    Text("${it.name}: ${it.score} очков", fontSize = 20.sp)
                }
                Spacer(Modifier.height(24.dp))
                Button(onClick = { screen = "SETUP" }) {
                    Text("Новая игра")
                }
            }
        }
    }
}

@Composable
fun SetupScreen(
    totalWordsLoaded: Int,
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
            Text("Настройки игры", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Загружено слов из таблицы: $totalWordsLoaded", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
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
