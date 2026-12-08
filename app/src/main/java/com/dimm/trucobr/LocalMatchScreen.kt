package com.dimm.trucobr

import android.media.AudioManager
import android.media.ToneGenerator
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dimm.trucobr.game.Card as PlayingCard
import com.dimm.trucobr.game.CardSuit
import com.dimm.trucobr.game.HandResult
import com.dimm.trucobr.game.MatchScore
import com.dimm.trucobr.game.PlayedCard
import com.dimm.trucobr.game.TrickOutcome
import com.dimm.trucobr.game.TrucoDeal
import com.dimm.trucobr.game.TrucoDealer
import com.dimm.trucobr.game.TrucoMatchEngine
import com.dimm.trucobr.game.TrucoRules
import com.dimm.trucobr.game.TrucoRuleset
import com.dimm.trucobr.game.TrucoScoring
import com.dimm.trucobr.game.TrucoBetState
import kotlin.random.Random

private val TableGreen = Color(0xFF14523B)
private val DarkGreen = Color(0xFF0B2119)
private val GoldAccent = Color(0xFFD2B16D)
private val CardIvory = Color(0xFFFFFCF4)
private val Ink = Color(0xFF18231D)

private data class LocalGameState(
    val rules: TrucoRules,
    val hands: Map<String, List<PlayingCard>>,
    val vira: PlayingCard,
    val tricks: List<TrickOutcome> = emptyList(),
    val score: MatchScore = MatchScore(),
    val message: String = "Sua vez! Escolha uma carta.",
    val lastTrick: String = "",
    val finished: Boolean = false,
    val lastHumanCard: PlayingCard? = null,
    val lastBotCard: PlayingCard? = null,
    val betState: TrucoBetState = TrucoBetState.initial(rules)
)

private fun newLocalGame(rules: TrucoRules): LocalGameState {
    val deal: TrucoDeal = TrucoDealer.deal(listOf("human", "bot"))
    return LocalGameState(
        rules = rules,
        hands = deal.hands,
        vira = deal.vira,
        betState = TrucoBetState.initial(rules)
    )
}

private fun chooseBotCard(hand: List<PlayingCard>, humanCard: PlayingCard, state: LocalGameState, difficulty: String): PlayingCard {
    if (difficulty == "Fácil") return hand.random()
    val comparison = Comparator<PlayingCard> { first, second ->
        com.dimm.trucobr.game.TrucoCardSystem.compare(first, second, state.vira, state.rules)
    }
    val winningCards = hand.filter {
        com.dimm.trucobr.game.TrucoCardSystem.compare(it, humanCard, state.vira, state.rules) > 0
    }
    if (difficulty == "Difícil") {
        return winningCards.minWithOrNull(comparison) ?: hand.minWithOrNull(comparison)!!
    }
    return if (winningCards.isNotEmpty() && Random.nextFloat() < 0.72f) {
        winningCards.minWithOrNull(comparison)!!
    } else hand.random()
}

private fun awardBetForfeit(state: LocalGameState, winningTeam: String, points: Int): LocalGameState {
    val nextScore = state.score.add(winningTeam, points)
    val matchWinner = nextScore.winner(state.rules.targetScore)
    if (matchWinner != null) {
        return state.copy(
            score = nextScore,
            message = if (matchWinner == "A") "PARTIDA VENCIDA! O adversário correu." else "Partida encerrada. Você correu e o bot venceu.",
            finished = true
        )
    }
    val deal = TrucoDealer.deal(listOf("human", "bot"))
    return state.copy(
        hands = deal.hands,
        vira = deal.vira,
        tricks = emptyList(),
        score = nextScore,
        betState = TrucoBetState.initial(state.rules),
        lastHumanCard = null,
        lastBotCard = null,
        lastTrick = "",
        message = if (winningTeam == "A") "O bot correu. Você marcou $points ponto(s)." else "Você correu. O bot marcou $points ponto(s)."
    )
}

private fun requestTruco(state: LocalGameState, difficulty: String): LocalGameState {
    if (state.finished || state.betState.pendingValue != null) return state
    val raised = try {
        state.betState.raise("A", state.rules)
    } catch (_: IllegalStateException) {
        return state.copy(message = "Não é possível aumentar a aposta agora.")
    }
    val botHand = state.hands["bot"].orEmpty()
    val strongCards = botHand.count {
        com.dimm.trucobr.game.TrucoCardSystem.isManilha(it, state.vira) ||
            com.dimm.trucobr.game.TrucoCardSystem.compare(
                it,
                com.dimm.trucobr.game.Card(com.dimm.trucobr.game.CardRank.TWO, CardSuit.OUROS),
                state.vira,
                state.rules
            ) >= 0
    }
    val foldChance = when (difficulty) {
        "Fácil" -> 0.42f
        "Difícil" -> 0.08f
        else -> 0.22f
    }
    if (strongCards == 0 && Random.nextFloat() < foldChance) {
        return awardBetForfeit(state, "A", raised.fold()).copy(
            message = "O bot correu do pedido de ${raised.pendingValue}!"
        )
    }

    var accepted = raised.accept()
    val canRaiseAgain = state.rules.scoreLadder.any { it > accepted.acceptedValue }
    val counterChance = when (difficulty) {
        "Fácil" -> 0.04f
        "Difícil" -> 0.38f
        else -> 0.16f
    }
    if (canRaiseAgain && strongCards >= 2 && Random.nextFloat() < counterChance) {
        accepted = accepted.raise("B", state.rules)
        return state.copy(
            betState = accepted,
            message = "O bot aceitou e aumentou para ${accepted.pendingValue}! Você aceita ou corre?"
        )
    }
    return state.copy(
        betState = accepted,
        message = "O bot aceitou o pedido. A mão vale ${accepted.acceptedValue} ponto(s)."
    )
}

private fun acceptTruco(state: LocalGameState): LocalGameState {
    if (state.betState.pendingValue == null || state.betState.lastRaisedByTeamId != "B") return state
    val accepted = state.betState.accept()
    return state.copy(
        betState = accepted,
        message = "Você aceitou! Esta mão vale ${accepted.acceptedValue} ponto(s)."
    )
}

private fun foldTruco(state: LocalGameState): LocalGameState {
    val requester = state.betState.lastRaisedByTeamId ?: return state
    if (state.betState.pendingValue == null) return state
    val points = state.betState.fold()
    val winner = if (requester == "A") "A" else "B"
    return awardBetForfeit(state, winner, points)
}

private fun playLocalCard(state: LocalGameState, card: PlayingCard, difficulty: String): LocalGameState {
    if (state.finished) return state
    val humanHand = state.hands["human"].orEmpty()
    if (card !in humanHand) return state

    val remainingHuman = humanHand - card
    val botHand = state.hands["bot"].orEmpty()
    if (botHand.isEmpty()) return state
    val botCard = chooseBotCard(botHand, card, state, difficulty)
    val remainingBot = botHand - botCard

    val outcome = TrucoMatchEngine.resolveTrick(
        plays = listOf(
            PlayedCard("human", card),
            PlayedCard("bot", botCard)
        ),
        teamByPlayer = mapOf("human" to "A", "bot" to "B"),
        vira = state.vira,
        rules = state.rules
    )
    val updatedTricks = state.tricks + outcome
    val completed = updatedTricks.size == 3 ||
        (updatedTricks.size >= 2 && (
            (updatedTricks[0].winningTeamId != null &&
                updatedTricks[0].winningTeamId == updatedTricks[1].winningTeamId) ||
            (updatedTricks[0].winningTeamId != null &&
                updatedTricks[1].winningTeamId == null) ||
            (updatedTricks[0].winningTeamId == null &&
                updatedTricks[1].winningTeamId != null)
        ))

    val trickLabel = when (outcome.winningTeamId) {
        "A" -> "Você venceu a vaza"
        "B" -> "O adversário venceu a vaza"
        else -> "Vaza empatada"
    }
    val hands = mapOf("human" to remainingHuman, "bot" to remainingBot)

    if (!completed) {
        return state.copy(
            hands = hands,
            tricks = updatedTricks,
            message = "$trickLabel. Jogue a próxima carta.",
            lastTrick = "$card  ×  $botCard",
            lastHumanCard = card,
            lastBotCard = botCard
        )
    }

    val handResult = TrucoMatchEngine.resolveHand(updatedTricks)
    val awardedValue = if (TrucoScoring.isSpecialHand(state.score, state.rules)) {
        TrucoScoring.specialHandValue(state.rules)
    } else {
        1
    }
    val nextScore = TrucoScoring.awardHand(
        score = state.score,
        result = handResult,
        handValue = if (awardedValue > 1) awardedValue else state.betState.acceptedValue,
        rules = state.rules
    )
    val winner = when (handResult) {
        is HandResult.Winner -> if (handResult.teamId == "A") "Você ganhou a mão!" else "O bot ganhou a mão."
        HandResult.Tie -> "Mão empatada. Ninguém pontuou."
    }
    val matchWinner = nextScore.winner(state.rules.targetScore)
    if (matchWinner != null) {
        return state.copy(
            hands = hands,
            tricks = updatedTricks,
            score = nextScore,
            message = if (matchWinner == "A") "PARTIDA VENCIDA! Você ganhou." else "Partida encerrada. O bot venceu.",
            lastTrick = "$card  ×  $botCard",
            finished = true,
            lastHumanCard = card,
            lastBotCard = botCard
        )
    }

    val nextDeal = TrucoDealer.deal(listOf("human", "bot"))
    return state.copy(
        hands = nextDeal.hands,
        vira = nextDeal.vira,
        betState = TrucoBetState.initial(state.rules),
        tricks = emptyList(),
        
        score = nextScore,
        message = "$winner Próxima mão: sua vez.",
        lastTrick = "$card  ×  $botCard",
        lastHumanCard = card,
        lastBotCard = botCard
    )
}

@Composable
fun LocalMatchScreen(
    onBack: () -> Unit = {},
    difficulty: String = "Normal",
    animationsEnabled: Boolean = true,
    soundEnabled: Boolean = true,
    vibrationEnabled: Boolean = true,
    onMatchFinished: (Boolean) -> Unit = {}
) {
    var resultRecorded by remember { mutableStateOf(false) }
    var selectedCard by remember { mutableStateOf<PlayingCard?>(null) }
    val view = LocalView.current
    val toneGenerator = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 55) }
    DisposableEffect(toneGenerator) { onDispose { toneGenerator.release() } }
    var selectedRuleset by remember { mutableStateOf(TrucoRuleset.PAULISTA) }
    var game by remember { mutableStateOf<LocalGameState?>(null) }
    val rules = if (selectedRuleset == TrucoRuleset.PAULISTA) TrucoRules.paulista() else TrucoRules.mineiro()

    Surface(Modifier.fillMaxSize(), color = DarkGreen) {
        if (game == null) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("TRUCO BR", color = GoldAccent, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                Text("MESA DE TREINO · OFFLINE", color = Color.White.copy(alpha = .65f), fontSize = 11.sp, letterSpacing = 2.sp)
                Spacer(Modifier.height(30.dp))
                Text("Escolha a modalidade", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RulesButton("PAULISTA", selectedRuleset == TrucoRuleset.PAULISTA) { selectedRuleset = TrucoRuleset.PAULISTA }
                    RulesButton("MINEIRO", selectedRuleset == TrucoRuleset.MINEIRO) { selectedRuleset = TrucoRuleset.MINEIRO }
                }
                Spacer(Modifier.height(18.dp))
                Text(if (selectedRuleset == TrucoRuleset.PAULISTA) "12 pontos · mão de onze" else "12 pontos · mão de dez (perfil configurável)", color = Color.White.copy(alpha = .75f), textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { resultRecorded = false; selectedCard = null; game = newLocalGame(rules) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF19B957), contentColor = Color.White),
                    shape = RoundedCornerShape(28.dp)) { Text("COMEÇAR PARTIDA", fontWeight = FontWeight.Black) }
                Spacer(Modifier.height(18.dp))
                OutlinedButton(onClick = onBack) { Text("VOLTAR AO INÍCIO", color = Color.White) }
            }
        } else {
            val current = game!!
            LaunchedEffect(current.finished, current.score.teamA, current.score.teamB) {
                if (current.finished && !resultRecorded) {
                    resultRecorded = true
                    onMatchFinished(current.score.teamA > current.score.teamB)
                }
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 13.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().height(58.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onBack, shape = RoundedCornerShape(28.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                        Text("‹", color = Color.White, fontSize = 27.sp)
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17251F)), shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                            Text(current.score.teamA.toString(), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                            Text("×", color = GoldAccent, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            Text(current.score.teamB.toString(), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    OutlinedButton(onClick = { selectedCard = null }, shape = RoundedCornerShape(28.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        Text("•••", color = Color.White, fontSize = 18.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Surface(color = Color(0xFF173D2D), shape = RoundedCornerShape(24.dp), border = androidx.compose.foundation.BorderStroke(1.dp, GoldAccent.copy(alpha = .6f))) {
                    Row(Modifier.padding(horizontal = 22.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(9.dp).background(Color(0xFF43E65D), CircleShape))
                        Text(if (current.betState.pendingValue != null) "DECIDA" else if (current.finished) "FIM DE JOGO" else "SUA VEZ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Card(
                    Modifier.weight(1f).fillMaxWidth(),
                    shape = RoundedCornerShape(48.dp),
                    colors = CardDefaults.cardColors(containerColor = TableGreen),
                    border = androidx.compose.foundation.BorderStroke(5.dp, Color(0xFF202A2A))
                ) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("ADVERSÁRIO", color = Color.White.copy(alpha = .78f), fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(5.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            repeat(3) { i -> PlayingCardView(current.hands["bot"]?.getOrNull(i), hidden = current.hands["bot"]?.getOrNull(i) != null) }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("TRUCO", color = Color(0xFFD8F2B0), fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text(if (current.rules.ruleset == TrucoRuleset.PAULISTA) "PAULISTA" else "MINEIRO", color = Color.White.copy(alpha = .55f), fontSize = 9.sp, letterSpacing = 2.sp)
                        Spacer(Modifier.height(9.dp))
                        Text("VIRA", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        PlayingCardView(current.vira, hidden = false)
                        if (current.lastTrick.isNotBlank()) {
                            Spacer(Modifier.height(7.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                PlayingCardView(current.lastHumanCard, false)
                                Text("×", color = GoldAccent, fontSize = 18.sp, fontWeight = FontWeight.Black)
                                PlayingCardView(current.lastBotCard, false)
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(current.message, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
                        if (current.betState.pendingValue != null && current.betState.lastRaisedByTeamId == "B") {
                            Spacer(Modifier.height(7.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { game = acceptTruco(current) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF19B957), contentColor = Color.White), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 3.dp)) { Text("ACEITAR") }
                                OutlinedButton(onClick = { game = foldTruco(current); selectedCard = null }) { Text("CORRER", color = Color.White) }
                            }
                        } else if (current.betState.pendingValue == null && current.betState.lastRaisedByTeamId != "A" && current.betState.acceptedValue < current.rules.scoreLadder.last() && !current.finished) {
                            TextButton(onClick = { game = requestTruco(current, difficulty) }, colors = ButtonDefaults.textButtonColors(contentColor = GoldAccent)) {
                                val nextValue = current.rules.scoreLadder.firstOrNull { it > current.betState.acceptedValue }
                                Text(if (nextValue == null) "PEDIR TRUCO" else "PEDIR $nextValue", fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("SUAS CARTAS", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 2.sp)
                        Spacer(Modifier.height(7.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            current.hands["human"].orEmpty().forEachIndexed { index, card ->
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = true,
                                    enter = if (animationsEnabled) fadeIn(tween(220, delayMillis = index * 70)) + slideInVertically(tween(220, delayMillis = index * 70)) { it / 3 } else EnterTransition.None
                                ) {
                                    Button(
                                        onClick = { selectedCard = card; if (vibrationEnabled) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) },
                                        enabled = !current.finished && current.betState.pendingValue == null,
                                        colors = ButtonDefaults.buttonColors(containerColor = if (selectedCard == card) Color(0xFFFFD56A) else CardIvory, contentColor = Ink, disabledContainerColor = CardIvory.copy(alpha = .55f)),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                                        modifier = Modifier.padding(horizontal = 3.dp).width(76.dp).height(108.dp)
                                    ) { CardFace(card) }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val card = selectedCard
                            if (card != null) {
                                if (soundEnabled) toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 75)
                                game = playLocalCard(current, card, difficulty)
                                selectedCard = null
                            }
                        },
                        enabled = selectedCard != null && !current.finished && current.betState.pendingValue == null,
                        modifier = Modifier.weight(1f).height(62.dp),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF19B957), contentColor = Color.White, disabledContainerColor = Color(0xFF286B48))
                    ) { Text("Jogar Carta", fontSize = 18.sp, fontWeight = FontWeight.Black) }
                    Button(
                        onClick = { game = foldTruco(current); selectedCard = null },
                        enabled = current.betState.pendingValue != null && current.betState.lastRaisedByTeamId == "B",
                        modifier = Modifier.weight(1f).height(62.dp),
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFA51F), contentColor = Color.White)
                    ) { Text("Fugir", fontSize = 18.sp, fontWeight = FontWeight.Black) }
                }
                if (current.finished) {
                    TextButton(onClick = { resultRecorded = false; selectedCard = null; game = newLocalGame(current.rules) }, colors = ButtonDefaults.textButtonColors(contentColor = GoldAccent)) { Text("NOVA PARTIDA") }
                }
                Text("Vazas \${current.tricks.size}/3 · mão vale \${current.betState.acceptedValue} · $difficulty", color = Color.White.copy(alpha = .48f), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
            }
        }
    }
}

@Composable
private fun RulesButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = if (selected) ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = DarkGreen)
    else ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
    if (selected) {
        Button(onClick = onClick, colors = colors) { Text(label, fontWeight = FontWeight.Bold) }
    } else {
        OutlinedButton(onClick = onClick, colors = colors) { Text(label) }
    }
}

@Composable
private fun ScoreBoard(player: Int, bot: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF18392C)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ScoreValue("VOCÊ", player)
            Text("×", color = GoldAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            ScoreValue("BOT", bot)
        }
    }
}

@Composable
private fun ScoreValue(label: String, score: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, letterSpacing = 1.sp)
        Text(score.toString(), color = GoldAccent, fontSize = 30.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun PlayingCardView(card: PlayingCard?, hidden: Boolean) {
    Card(
        modifier = Modifier.width(62.dp).height(88.dp).padding(2.dp),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = if (hidden) Color(0xFF244D3D) else CardIvory)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (hidden) {
                Text("TRUCO", color = GoldAccent, fontSize = 9.sp, fontWeight = FontWeight.Black)
            } else if (card != null) {
                CardFace(card)
            }
        }
    }
}

@Composable
private fun CardFace(card: PlayingCard) {
    val red = card.suit == CardSuit.OUROS || card.suit == CardSuit.COPAS
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(
            card.rank.label,
            color = if (red) Color(0xFFB52D32) else Ink,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black
        )
        Text(
            card.suit.symbol,
            color = if (red) Color(0xFFB52D32) else Ink,
            fontSize = 24.sp
        )
    }
}
