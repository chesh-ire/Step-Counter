package com.example.stepcounter.ui.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.stepcounter.cat.CatMood
import com.example.stepcounter.cat.CatMoods
import com.example.stepcounter.cat.CatProfile
import com.example.stepcounter.ui.MainViewModel
import com.example.stepcounter.ui.cat.CatAvatar
import com.example.stepcounter.ui.cat.CatHeadTip
import com.example.stepcounter.ui.cat.CatPickerDialog
import com.example.stepcounter.ui.components.BottomNavigationBar
import com.example.stepcounter.ui.theme.*
import com.example.stepcounter.widget.StepWidgetProvider
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onNavigateToFriends: () -> Unit,
    onNavigateToWater: () -> Unit,
    onNavigateToAnalytics: () -> Unit,
    onSetGoals: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onLogFood: () -> Unit
) {
    val steps by viewModel.todaySteps.collectAsStateWithLifecycle()
    val distanceKm by viewModel.todayDistanceKm.collectAsStateWithLifecycle()
    val caloriesConsumed by viewModel.todayCaloriesConsumed.collectAsStateWithLifecycle()
    val caloriesBurned by viewModel.todayCaloriesBurned.collectAsStateWithLifecycle()
    val activeMinutes by viewModel.todayActiveMinutes.collectAsStateWithLifecycle()
    val userGoals by viewModel.userGoals.collectAsStateWithLifecycle()
    val cat by viewModel.catProfile.collectAsStateWithLifecycle()
    val catMood by viewModel.catMood.collectAsStateWithLifecycle()
    val needsCatAdoption by viewModel.needsCatAdoption.collectAsStateWithLifecycle()
    var showCatPicker by remember { mutableStateOf(false) }

    if (needsCatAdoption || showCatPicker) {
        CatPickerDialog(
            current = cat,
            canDismiss = !needsCatAdoption,
            onDismiss = { showCatPicker = false },
            onSave = { breed, name ->
                viewModel.adoptCat(breed, name)
                showCatPicker = false
            }
        )
    }

    val netCalories = (caloriesConsumed - caloriesBurned)

    val context = LocalContext.current
    var showWidgetHelp by remember { mutableStateOf(false) }
    if (showWidgetHelp) {
        AlertDialog(
            onDismissRequest = { showWidgetHelp = false },
            confirmButton = {
                TextButton(onClick = { showWidgetHelp = false }) { Text("Got it", color = AccentCyan) }
            },
            title = { Text("Add the step widget", color = TextWhite) },
            text = {
                Text(
                    "Your launcher doesn't support adding widgets from inside apps. " +
                        "Long-press an empty spot on your home screen, tap Widgets, " +
                        "then find StepCounter → Daily Steps.",
                    color = TextGray
                )
            },
            containerColor = CardNavy
        )
    }

    Scaffold(
        containerColor = DeepNavy,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Steps Tracker", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(
                            text = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date()),
                            color = TextGray,
                            fontSize = 12.sp
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (!StepWidgetProvider.requestPin(context)) showWidgetHelp = true
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Widgets,
                            contentDescription = "Add step widget to home screen",
                            tint = AccentCyan
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent)
            )
        },
        bottomBar = {
            BottomNavigationBar(
                currentRoute = "home",
                onHome = {},
                onFriends = onNavigateToFriends,
                onWater = onNavigateToWater,
                onStats = onNavigateToAnalytics,
                onGoals = onSetGoals,
                onProfile = onNavigateToProfile
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            item { Spacer(modifier = Modifier.height(20.dp)) }

            // Steps Gauge
            item {
                StepsGauge(
                    steps = steps,
                    goal = userGoals.stepGoal,
                    cat = cat,
                    catMood = catMood,
                    onChangeCat = { showCatPicker = true }
                )
            }

            item { Spacer(modifier = Modifier.height(32.dp)) }

            // Triple Stats Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MiniStatItem(String.format(Locale.getDefault(), "%.1f", distanceKm), "km", "Distance")
                    MiniStatItem(caloriesBurned.toString(), "kcal", "Burned")
                    MiniStatItem(activeMinutes.toString(), "min", "Active Time")
                }
            }

            item { Spacer(modifier = Modifier.height(32.dp)) }

            // Calorie Intake Card - Commented out for now
            /*
            item {
                CalorieIntakeCard(
                    consumed = caloriesConsumed,
                    net = netCalories,
                    onClick = onLogFood
                )
            }
            */

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun StepsGauge(
    steps: Int,
    goal: Int,
    cat: CatProfile? = null,
    catMood: CatMood = CatMood.CONTENT,
    onChangeCat: () -> Unit = {}
) {
    val progress = if (goal > 0) steps.toFloat() / goal else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 1500), label = ""
    )
    val formattedSteps = String.format(Locale.getDefault(), "%,d", steps)
    val formattedGoal = String.format(Locale.getDefault(), "%,d", goal)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(260.dp)) {
            androidx.compose.foundation.Canvas(modifier = Modifier.size(240.dp)) {
                drawArc(
                    color = CardNavy,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to AccentCyan,
                        0.5f to AccentBlue,
                        1f to AccentCyan
                    ),
                    startAngle = 135f,
                    sweepAngle = 270f * animatedProgress,
                    useCenter = false,
                    style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            if (cat != null) {
                // Cat head riding the tip of the progress arc. The arc's centre line is the
                // edge of the 240dp canvas, i.e. a 120dp radius from the gauge centre.
                val tipAngle = Math.toRadians(135.0 + 270.0 * animatedProgress)
                val tipRadius = 120.dp
                CatHeadTip(
                    breed = cat.breed,
                    mood = catMood,
                    modifier = Modifier
                        .offset(
                            x = tipRadius * kotlin.math.cos(tipAngle).toFloat(),
                            y = tipRadius * kotlin.math.sin(tipAngle).toFloat()
                        )
                        .size(38.dp)
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CatAvatar(
                        breed = cat.breed,
                        mood = catMood,
                        name = cat.name,
                        modifier = Modifier.size(108.dp),
                        onLongPress = onChangeCat
                    )
                    Text(
                        text = formattedSteps,
                        style = MaterialTheme.typography.headlineLarge,
                        color = TextWhite,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = "of $formattedGoal steps",
                        color = AccentCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formattedSteps,
                        style = MaterialTheme.typography.displayMedium,
                        color = TextWhite,
                        fontWeight = FontWeight.Black
                    )
                    Text(text = "Steps", color = TextWhite, fontSize = 18.sp)
                    Text(
                        text = "Goal: $formattedGoal",
                        color = AccentCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        if (cat != null) {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            Text(
                text = CatMoods.caption(cat.name, catMood, hour),
                color = TextWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Tap to pet · hold to change cat",
                color = TextGray,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun MiniStatItem(value: String, unit: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text = value, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.width(2.dp))
            Text(text = unit, color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(text = label, color = TextGray, fontSize = 12.sp)
    }
}

@Composable
fun CalorieIntakeCard(consumed: Int, net: Int, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = CardNavy)
    ) {
        Row(
            modifier = Modifier.padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Food Intake", color = TextGray, fontSize = 14.sp)
                Text(
                    text = "$consumed kcal",
                    color = TextWhite,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Net: $net kcal",
                    color = if (net > 0) CalorieOrange else AccentCyan,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(CalorieOrange.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Restaurant, contentDescription = null, tint = CalorieOrange)
            }
        }
    }
}
