package com.example.stepcounter.ui.cat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.stepcounter.cat.CatBreed
import com.example.stepcounter.cat.CatMood
import com.example.stepcounter.cat.CatPainter
import com.example.stepcounter.cat.CatProfile
import com.example.stepcounter.cat.CatPurrFeedback
import com.example.stepcounter.ui.theme.AccentCyan
import com.example.stepcounter.ui.theme.CardNavy
import com.example.stepcounter.ui.theme.DeepNavy
import com.example.stepcounter.ui.theme.TextGray
import com.example.stepcounter.ui.theme.TextWhite
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PURR_DURATION_MS = 2000L
private val HeartPink = androidx.compose.ui.graphics.Color(0xFFFF6B8B)

/** Static cat drawing (no interaction). Give it a square modifier. */
@Composable
fun CatImage(breed: CatBreed, mood: CatMood, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawIntoCanvas { CatPainter.draw(it.nativeCanvas, size.minDimension, breed, mood) }
    }
}

/** Static cat head (ears + face). Used next to member names on leaderboards. */
@Composable
fun CatHeadImage(breed: CatBreed, mood: CatMood, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawIntoCanvas { CatPainter.drawHead(it.nativeCanvas, size.minDimension, breed, mood) }
    }
}

/** Head-only cat used as the tip of the step gauge's progress arc. Bobs gently while awake. */
@Composable
fun CatHeadTip(breed: CatBreed, mood: CatMood, modifier: Modifier = Modifier) {
    val bob by rememberInfiniteTransition(label = "tipBob").animateFloat(
        initialValue = -1.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(450, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bob"
    )
    val asleep = mood == CatMood.ASLEEP
    Canvas(modifier.graphicsLayer { translationY = if (asleep) 0f else bob * density }) {
        drawIntoCanvas { CatPainter.drawHead(it.nativeCanvas, size.minDimension, breed, mood) }
    }
}

/**
 * The interactive cat: breathes, wags its tail by mood, purrs (sound + vibration + hearts)
 * when tapped, and only twitches an ear when tapped while asleep.
 */
@Composable
fun CatAvatar(
    breed: CatBreed,
    mood: CatMood,
    name: String,
    modifier: Modifier = Modifier,
    onLongPress: () -> Unit = {}
) {
    val context = LocalContext.current
    val feedback = remember { CatPurrFeedback(context) }
    DisposableEffect(Unit) { onDispose { feedback.release() } }

    val scope = rememberCoroutineScope()
    val currentMood by rememberUpdatedState(mood)
    val currentOnLongPress by rememberUpdatedState(onLongPress)

    var purring by remember { mutableStateOf(false) }
    var purrJob by remember { mutableStateOf<Job?>(null) }
    val heartBursts = remember { mutableStateListOf<Long>() }
    val squish = remember { Animatable(1f) }
    val wiggle = remember { Animatable(0f) }
    val earTwitch = remember { Animatable(0f) }

    val asleep = mood == CatMood.ASLEEP
    val idle = rememberInfiniteTransition(label = "catIdle")
    val breathe by idle.animateFloat(
        initialValue = 1f,
        targetValue = if (asleep) 1.04f else 1.02f,
        animationSpec = infiniteRepeatable(tween(if (asleep) 1800 else 1100), RepeatMode.Reverse),
        label = "breathe"
    )
    val wag by idle.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            tween(
                when (mood) {
                    CatMood.ECSTATIC -> 220
                    CatMood.HAPPY -> 420
                    CatMood.CONTENT -> 900
                    else -> 1600
                }
            ),
            RepeatMode.Reverse
        ),
        label = "wag"
    )

    Box(
        modifier = modifier
            .semantics { contentDescription = "$name the cat. Tap to pet, long-press to change cat." }
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { currentOnLongPress() },
                    onTap = {
                        if (currentMood == CatMood.ASLEEP) {
                            feedback.sleepyTwitch()
                            scope.launch {
                                earTwitch.animateTo(22f, tween(70))
                                earTwitch.animateTo(0f, spring(dampingRatio = 0.3f, stiffness = 500f))
                            }
                        } else {
                            feedback.purr()
                            purring = true
                            heartBursts += System.nanoTime()
                            scope.launch {
                                squish.animateTo(0.88f, tween(90))
                                squish.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 300f))
                            }
                            scope.launch {
                                for (angle in floatArrayOf(-5f, 5f, -4f, 4f, -2f, 0f)) {
                                    wiggle.animateTo(angle, tween(70))
                                }
                            }
                            purrJob?.cancel()
                            purrJob = scope.launch {
                                delay(PURR_DURATION_MS)
                                purring = false
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Crossfade(targetState = mood, animationSpec = tween(600), label = "catMood") { m ->
            Canvas(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        scaleX = squish.value * (2f - breathe)
                        scaleY = squish.value * breathe
                        rotationZ = wiggle.value
                    }
            ) {
                drawIntoCanvas {
                    CatPainter.draw(
                        canvas = it.nativeCanvas,
                        size = size.minDimension,
                        breed = breed,
                        mood = m,
                        purring = purring && m != CatMood.ASLEEP,
                        earTwitch = earTwitch.value,
                        tailWag = if (m == CatMood.ASLEEP) 0f else wag
                    )
                }
            }
        }

        if (asleep) SleepingZs(Modifier.align(Alignment.TopEnd))

        AnimatedVisibility(
            visible = purring && !asleep,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = (-6).dp)
        ) {
            Text(
                "purrr~",
                color = DeepNavy,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(TextWhite)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        heartBursts.forEach { id ->
            key(id) { HeartBurst(onFinished = { heartBursts.remove(id) }) }
        }
    }
}

@Composable
private fun HeartBurst(onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1200, easing = LinearOutSlowInEasing))
        onFinished()
    }
    val p = progress.value
    Box(Modifier.fillMaxSize()) {
        listOf(-26 to 0f, 0 to 0.15f, 24 to 0.3f).forEach { (dx, delayFrac) ->
            val local = ((p - delayFrac) / (1f - delayFrac)).coerceIn(0f, 1f)
            if (local > 0f) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = HeartPink,
                    modifier = Modifier
                        .size((14 + 6 * local).dp)
                        .align(Alignment.Center)
                        .offset(x = dx.dp, y = (-20 - 50 * local).dp)
                        .alpha(if (local < 0.6f) 1f else (1f - local) / 0.4f)
                )
            }
        }
    }
}

@Composable
private fun SleepingZs(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "zzz")
    val phase by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "zPhase"
    )
    Box(modifier.size(40.dp)) {
        for (i in 0 until 3) {
            val local = (phase + i / 3f) % 1f
            Text(
                "z",
                color = TextWhite,
                fontSize = (10 + 6 * local).sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (14 * local).dp, y = (-26 * local).dp)
                    .alpha(if (local < 0.15f) local / 0.15f else 1f - local)
            )
        }
    }
}

/**
 * Lets the user pick one of the five cats and name it.
 * When [canDismiss] is false (first adoption) the user must choose before continuing.
 */
@Composable
fun CatPickerDialog(
    current: CatProfile?,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
    onSave: (CatBreed, String) -> Unit
) {
    var breed by remember { mutableStateOf(current?.breed ?: CatBreed.GINGER) }
    var name by remember { mutableStateOf(current?.name ?: breed.suggestedName) }
    var nameEdited by remember { mutableStateOf(current != null) }

    AlertDialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        containerColor = CardNavy,
        title = {
            Text(
                if (current == null) "Adopt a cat" else "Your cat",
                color = TextWhite,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (current == null) {
                    Text(
                        "Your cat gets happier the more you walk. It sleeps at 11pm and wakes up when you start walking.",
                        color = TextGray,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                }
                CatImage(breed, CatMood.HAPPY, Modifier.size(120.dp))
                Text(breed.label, color = AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CatBreed.entries.forEach { option ->
                        val selected = option == breed
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(DeepNavy)
                                .border(2.dp, if (selected) AccentCyan else DeepNavy, CircleShape)
                                .clickable {
                                    breed = option
                                    if (!nameEdited) name = option.suggestedName
                                }
                                .semantics { contentDescription = option.label },
                            contentAlignment = Alignment.Center
                        ) {
                            CatImage(option, CatMood.CONTENT, Modifier.size(40.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(MAX_NAME_LENGTH)
                        nameEdited = true
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        focusedBorderColor = AccentCyan,
                        focusedLabelColor = AccentCyan,
                        unfocusedLabelColor = TextGray,
                        cursorColor = AccentCyan
                    )
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(breed, name.trim()) }
            ) { Text(if (current == null) "Adopt" else "Save", color = AccentCyan) }
        },
        dismissButton = if (canDismiss) {
            { TextButton(onClick = onDismiss) { Text("Cancel", color = TextGray) } }
        } else null
    )
}

private const val MAX_NAME_LENGTH = 16
