package com.nova.driver.feature.onboard

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nova.designsystem.components.IconTile
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.components.NovaOutlinedButton
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.icons.NovaIcons
import com.nova.designsystem.theme.NovaTheme
import com.nova.driver.R
import com.nova.driver.feature.common.SubPage
import com.nova.driver.navigation.Navigator
import kotlinx.coroutines.delay

/** Local persistence for driver safety training progress and Nova Safety Certified badge. */
object TrainingPrefs {
    private const val PREFS = "nova_driver_training"
    private const val KEY_CERTIFIED = "certified"
    private const val KEY_SCORE = "quiz_score"
    private const val KEY_WATCHED = "watched_video"

    /** Compose observable tick so PendingScreen updates immediately when returning from training. */
    var revision by mutableIntStateOf(0)
        private set

    fun isCertified(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CERTIFIED, false)

    fun quizScore(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_SCORE, 0)

    fun watchedVideo(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WATCHED, false)

    fun markVideoWatched(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_WATCHED, true)
            .apply()
        revision++
    }

    fun saveQuizResult(context: Context, score: Int, passed: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_SCORE, score)
            .putBoolean(KEY_CERTIFIED, passed)
            .apply()
        revision++
    }
}

private data class TrainingChapter(val label: String, val startMs: Int)

private data class TrainingModule(
    val number: String,
    val title: String,
    val subtitle: String,
    val businessImpact: String,
    val icon: ImageVector,
    val chapterStartMs: Int,
    val doList: List<String>,
    val neverList: List<String>,
)

private data class QuizQuestion(
    val prompt: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
)

private val TrainingChapters = listOf(
    TrainingChapter("Intro", 0),
    TrainingChapter("1. Pickup PIN", 15_900),
    TrainingChapter("2. Hospitality", 32_800),
    TrainingChapter("3. Road Safety", 51_200),
    TrainingChapter("4. Privacy", 67_100),
    TrainingChapter("5. Safety Shield", 82_900),
)

private val TrainingModules = listOf(
    TrainingModule(
        number = "01",
        title = "Verify Every Pickup",
        subtitle = "Right rider, right destination before moving",
        businessImpact = "Eliminates wrong-car disputes & costly cancellations",
        icon = NovaIcons.Keypad,
        chapterStartMs = 15_900,
        doList = listOf(
            "Greet the rider warmly and ask them to confirm their name.",
            "Double-check the destination together before sliding to start.",
            "Enter the rider's 4-digit Trip PIN in the app whenever prompted.",
        ),
        neverList = listOf(
            "Start a trip without confirming the rider matches the booking.",
            "Accept off-app cash side-rides that void Nova's insurance & GPS safety.",
        ),
    ),
    TrainingModule(
        number = "02",
        title = "Five-Star Hospitality",
        subtitle = "Small details that turn riders into regulars",
        businessImpact = "Drives higher ratings, bigger tips & repeat demand",
        icon = NovaIcons.Star,
        chapterStartMs = 32_800,
        doList = listOf(
            "Keep a clean, smoke-free cabin with comfortable climate control.",
            "Respect Quiet Ride, luggage assistance, and wheelchair accessibility needs.",
            "Accelerate and brake smoothly so every rider feels relaxed.",
        ),
        neverList = listOf(
            "Refuse service animals or riders with folding mobility aids.",
            "Play loud audio or take personal calls while a rider is in the car.",
        ),
    ),
    TrainingModule(
        number = "03",
        title = "Defensive Driving & Safe Stops",
        subtitle = "Full road focus and safe curbside drop-offs",
        businessImpact = "Protects your licence, vehicle & zero-incident record",
        icon = NovaIcons.Car,
        chapterStartMs = 51_200,
        doList = listOf(
            "Keep your phone securely mounted on the dashboard at all times.",
            "Pull into legal, well-lit curbside spots away from intersections.",
            "Check mirrors for cyclists and traffic before unlocking doors.",
        ),
        neverList = listOf(
            "Text, scroll, or hold your phone while the vehicle is moving.",
            "Stop in active bike lanes, bus stops, or blind corners.",
        ),
    ),
    TrainingModule(
        number = "04",
        title = "Respect & Masked Privacy",
        subtitle = "Professional boundaries on every single trip",
        businessImpact = "Builds lasting community trust in the Nova brand",
        icon = NovaIcons.Lock,
        chapterStartMs = 67_100,
        doList = listOf(
            "Use Nova's in-app chat and masked voice calls for pickup coordination.",
            "Treat every rider with equal dignity and zero discrimination.",
            "Check the back seat after drop-off and report lost items in-app.",
        ),
        neverList = listOf(
            "Save a rider's personal phone number or contact them after the trip.",
            "Ask intrusive personal questions or make unwelcome remarks.",
        ),
    ),
    TrainingModule(
        number = "05",
        title = "Safety Shield & 24/7 SOS",
        subtitle = "Your personal safety always comes first",
        businessImpact = "Zero-penalty safety cancels protect your rating",
        icon = NovaIcons.ShieldCheck,
        chapterStartMs = 82_900,
        doList = listOf(
            "Trust your instincts — if anything feels unsafe, pull into a public spot and end the trip.",
            "Use the in-app SOS Shield to share live GPS immediately with Nova Desk.",
            "Report safety incidents right away so our team can protect other drivers.",
        ),
        neverList = listOf(
            "Stay in an unsafe situation out of worry for your acceptance or cancellation rate.",
            "Engage in confrontation — prioritize de-escalation and call emergency services if needed.",
        ),
    ),
)

private val CertificationQuiz = listOf(
    QuizQuestion(
        prompt = "A passenger opens your door and asks \"Are you my Nova?\" without giving a name. What should you do first?",
        options = listOf(
            "Start driving right away to keep your pickup time fast",
            "Ask them to confirm their name, destination, and 4-digit Trip PIN",
            "Ask for their personal phone number to double-check",
        ),
        correctIndex = 1,
        explanation = "Confirming the rider's name, destination, and 4-digit Trip PIN prevents wrong-car mix-ups and protects both of you.",
    ),
    QuizQuestion(
        prompt = "A rider booked with \"Quiet Ride\" enabled and has a folding wheelchair. What is the Nova standard?",
        options = listOf(
            "Keep conversation minimal and warmly assist with loading the wheelchair safely",
            "Cancel because wheelchairs take extra loading time",
            "Chat throughout the trip to seem friendly",
        ),
        correctIndex = 0,
        explanation = "Respecting accessibility and Quiet Ride preferences builds 5-star ratings, tips, and loyal repeat riders.",
    ),
    QuizQuestion(
        prompt = "You arrive at a busy drop-off next to an active cycle lane. What is the safest way to let the rider out?",
        options = listOf(
            "Stop directly in the cycle lane with hazard lights on",
            "Pull into a legal, well-lit curb spot and check mirrors for cyclists before doors open",
            "Stop in the middle lane so the rider can hop out quickly",
        ),
        correctIndex = 1,
        explanation = "Legal, well-lit curb stops and checking mirrors for cyclists prevent dooring injuries and keep everyone safe.",
    ),
    QuizQuestion(
        prompt = "After drop-off, you spot a rider's wallet on the back seat. What should you do?",
        options = listOf(
            "Report the lost item directly in the Nova Driver app so return is coordinated securely",
            "Look inside for their address and drive back to their house unannounced",
            "Wait until the end of the week to see if they call",
        ),
        correctIndex = 0,
        explanation = "Reporting lost items in-app keeps privacy intact, logs the return cleanly, and turns a stressful moment into rider loyalty.",
    ),
    QuizQuestion(
        prompt = "Mid-trip, a passenger becomes aggressive and you feel unsafe. What does Nova guarantee?",
        options = listOf(
            "You must finish the trip or your driver rating will drop",
            "Pull over in a well-lit public spot, end the trip, and tap SOS — safety cancels never hurt your rating",
            "Turn off the app so GPS stops tracking",
        ),
        correctIndex = 1,
        explanation = "Your safety always comes first. Tap the SOS Shield to stream live GPS to Nova Desk; safety cancellations carry zero rating penalty.",
    ),
)

@Composable
fun SafetyTrainingScreen(nav: Navigator) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current

    var certified by remember { mutableStateOf(TrainingPrefs.isCertified(context)) }
    var watchedVideo by remember { mutableStateOf(TrainingPrefs.watchedVideo(context)) }
    var expandedModule by remember { mutableIntStateOf(0) }
    var seekRequestMs by remember { mutableStateOf<Pair<Int, Int>?>(null) } // (ms, nonce)
    var seekNonce by remember { mutableIntStateOf(0) }

    val selectedAnswers = remember { mutableStateMapOf<Int, Int>() }
    var quizSubmitted by remember { mutableStateOf(certified) }
    var savedScore by remember { mutableIntStateOf(TrainingPrefs.quizScore(context)) }

    val requestSeek: (Int) -> Unit = { ms ->
        seekNonce += 1
        seekRequestMs = ms to seekNonce
    }

    SubPage("Safety & Excellence", onBack = { nav.back() }) {
        // Hero Certification Status Banner
        if (certified) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(NovaTheme.colors.cta)
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ShapeBadge(NovaShape.Burst, 54.dp, NovaTheme.colors.onCta) {
                    Icon(NovaIcons.ShieldCheck, null, tint = NovaTheme.colors.cta, modifier = Modifier.size(26.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "NOVA SAFETY CERTIFIED",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.2.sp,
                        color = NovaTheme.colors.onCta,
                    )
                    Text(
                        "Training complete · $savedScore/${CertificationQuiz.size} passed",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NovaTheme.colors.onCta,
                    )
                    Text(
                        "Replay the briefing or review any standard below anytime.",
                        fontSize = 13.sp,
                        color = NovaTheme.colors.onCta.copy(alpha = 0.85f),
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(c.surfaceContainerHigh)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(NovaTheme.colors.cta)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "2 MIN ACADEMY",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp,
                            color = NovaTheme.colors.onCta,
                        )
                    }
                    if (watchedVideo) {
                        Text("Video watched ✓", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.primary)
                    }
                }
                Text(
                    "Trust builds your business",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                )
                Text(
                    "Watch the narrated briefing and pass the 5-question scenario check to earn your Nova Safety Certified badge.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = c.onSurfaceVariant,
                )
            }
        }

        // Built-in Offline HD Narrated Video Player + Chapter Bar
        TrainingVideoPlayer(
            seekRequest = seekRequestMs,
            onVideoWatched = {
                if (!watchedVideo) {
                    watchedVideo = true
                    TrainingPrefs.markVideoWatched(context)
                }
            },
        )

        // 5 Interactive Playbook Modules
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("The 5 Nova Standards", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text("Tap to expand", fontSize = 13.sp, color = c.onSurfaceVariant)
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TrainingModules.forEachIndexed { idx, mod ->
                val open = expandedModule == idx
                Surface(
                    onClick = { expandedModule = if (open) -1 else idx },
                    shape = RoundedCornerShape(24.dp),
                    color = if (open) c.surfaceContainerHigh else c.surfaceContainer,
                    border = if (open) BorderStroke(1.5.dp, c.primary.copy(alpha = 0.45f)) else null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            IconTile(
                                mod.icon,
                                if (open) NovaTheme.colors.cta else c.primaryContainer,
                                if (open) NovaTheme.colors.onCta else c.onPrimaryContainer,
                                size = 46.dp,
                                radius = 16.dp,
                                iconSize = 22.dp,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "MODULE ${mod.number}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.sp,
                                    color = c.primary,
                                )
                                Text(mod.title, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                Text(mod.subtitle, fontSize = 13.sp, color = c.onSurfaceVariant)
                            }
                            Icon(if (open) NovaIcons.Down else NovaIcons.Chev, null, tint = c.onSurfaceVariant)
                        }

                        AnimatedVisibility(
                            visible = open,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Business Impact Pill
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(c.primaryContainer.copy(alpha = 0.65f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(NovaIcons.TrendUp, null, Modifier.size(18.dp), tint = c.onPrimaryContainer)
                                    Text(
                                        mod.businessImpact,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.onPrimaryContainer,
                                    )
                                }

                                Text("Always do", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = c.primary)
                                mod.doList.forEach { item ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                        Icon(NovaIcons.Check, null, Modifier.padding(top = 2.dp).size(16.dp), tint = c.primary)
                                        Text(item, fontSize = 14.sp, lineHeight = 20.sp)
                                    }
                                }

                                Text("Never do", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = c.error)
                                mod.neverList.forEach { item ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                        Icon(NovaIcons.Close, null, Modifier.padding(top = 2.dp).size(16.dp), tint = c.error)
                                        Text(item, fontSize = 14.sp, lineHeight = 20.sp, color = c.onSurfaceVariant)
                                    }
                                }

                                TextButton(
                                    onClick = { requestSeek(mod.chapterStartMs) },
                                    modifier = Modifier.align(Alignment.End),
                                ) {
                                    Icon(NovaIcons.Play, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Jump to video chapter", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5-Question Certification Check
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(c.surfaceContainer)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(NovaIcons.Trophy, NovaTheme.colors.cta, NovaTheme.colors.onCta, size = 44.dp, radius = 14.dp)
                Column(Modifier.weight(1f)) {
                    Text("Certification Check", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Score at least 4 of ${CertificationQuiz.size} to unlock your Nova Safety Certified badge.",
                        fontSize = 13.sp,
                        color = c.onSurfaceVariant,
                    )
                }
            }

            val answeredCount = selectedAnswers.size
            LinearProgressIndicator(
                progress = { answeredCount / CertificationQuiz.size.toFloat() },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = NovaTheme.colors.cta,
                trackColor = c.surfaceContainerHigh,
            )

            CertificationQuiz.forEachIndexed { qIdx, q ->
                val chosen = selectedAnswers[qIdx]
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(c.surface)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Q${qIdx + 1} · ${q.prompt}",
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    q.options.forEachIndexed { optIdx, optText ->
                        val isSelected = chosen == optIdx
                        val isCorrect = optIdx == q.correctIndex
                        val bg by animateColorAsState(
                            when {
                                chosen != null && isCorrect -> c.primaryContainer
                                chosen != null && isSelected && !isCorrect -> c.errorContainer
                                else -> c.surfaceContainerLow
                            },
                            label = "optBg",
                        )
                        val fg = when {
                            chosen != null && isCorrect -> c.onPrimaryContainer
                            chosen != null && isSelected && !isCorrect -> c.onErrorContainer
                            else -> c.onSurface
                        }
                        Surface(
                            onClick = { selectedAnswers[qIdx] = optIdx; quizSubmitted = false },
                            shape = RoundedCornerShape(14.dp),
                            color = bg,
                            border = if (isSelected) BorderStroke(1.5.dp, if (isCorrect) c.primary else c.error) else null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                chosen != null && isCorrect -> c.primary
                                                chosen != null && isSelected && !isCorrect -> c.error
                                                else -> c.surfaceContainerHighest
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (chosen != null && isCorrect) {
                                        Icon(NovaIcons.Check, null, Modifier.size(14.dp), tint = c.onPrimary)
                                    } else if (chosen != null && isSelected) {
                                        Icon(NovaIcons.Close, null, Modifier.size(14.dp), tint = c.onError)
                                    }
                                }
                                Text(optText, fontSize = 14.sp, lineHeight = 19.sp, color = fg, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    if (chosen != null) {
                        val right = chosen == q.correctIndex
                        Text(
                            (if (right) "Correct · " else "Review · ") + q.explanation,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (right) c.primary else c.error,
                        )
                    }
                }
            }

            val currentScore = CertificationQuiz.indices.count { selectedAnswers[it] == CertificationQuiz[it].correctIndex }
            val allAnswered = selectedAnswers.size == CertificationQuiz.size

            if (quizSubmitted && !certified && allAnswered) {
                Text(
                    "You scored $currentScore/${CertificationQuiz.size}. Review any missed answers above and tap submit again to earn your badge.",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.error,
                )
            }

            if (certified && !allAnswered) {
                NovaOutlinedButton(
                    "Retake certification check",
                    onClick = { selectedAnswers.clear(); quizSubmitted = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                NovaButton(
                    when {
                        !allAnswered -> "Answer ${CertificationQuiz.size - answeredCount} more to certify"
                        currentScore >= 4 -> "Claim Nova Safety Badge ($currentScore/${CertificationQuiz.size})"
                        else -> "Submit check ($currentScore/${CertificationQuiz.size})"
                    },
                    enabled = allAnswered,
                    onClick = {
                        quizSubmitted = true
                        val passed = currentScore >= 4
                        savedScore = currentScore
                        if (passed) {
                            certified = true
                            TrainingPrefs.saveQuizResult(context, currentScore, true)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun TrainingVideoPlayer(
    seekRequest: Pair<Int, Int>?,
    onVideoWatched: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val videoUri = remember(context) {
        Uri.parse("android.resource://${context.packageName}/${R.raw.nova_safety_training}")
    }

    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var durationMs by remember { mutableIntStateOf(106_620) }
    var positionMs by remember { mutableIntStateOf(0) }
    var userDragging by remember { mutableStateOf(false) }

    // Poll current position while playing
    LaunchedEffect(playing, videoViewRef) {
        while (playing) {
            val vv = videoViewRef
            if (vv != null && !userDragging) {
                val pos = runCatching { vv.currentPosition }.getOrDefault(positionMs)
                positionMs = pos
                if (durationMs > 0 && pos >= (durationMs * 0.85f).toInt()) {
                    onVideoWatched()
                }
            }
            delay(250)
        }
    }

    // Handle external chapter jump requests
    LaunchedEffect(seekRequest) {
        val (targetMs, _) = seekRequest ?: return@LaunchedEffect
        val vv = videoViewRef ?: return@LaunchedEffect
        vv.seekTo(targetMs)
        positionMs = targetMs
        if (!vv.isPlaying) {
            vv.start()
            playing = true
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
            mediaPlayerRef = null
        }
    }

    val togglePlay = {
        val vv = videoViewRef
        if (vv != null) {
            if (vv.isPlaying) {
                vv.pause()
                playing = false
            } else {
                if (positionMs >= durationMs - 500) vv.seekTo(0)
                vv.start()
                playing = true
            }
        }
    }

    val seekDelta: (Int) -> Unit = { delta ->
        val vv = videoViewRef
        if (vv != null) {
            val next = (positionMs + delta).coerceIn(0, durationMs)
            vv.seekTo(next)
            positionMs = next
        }
    }

    val activeChapterIdx = remember(positionMs) {
        TrainingChapters.indexOfLast { positionMs >= it.startMs }.coerceAtLeast(0)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF0B0F1A))
            .border(1.dp, c.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(28.dp)),
    ) {
        // 16:9 Video Stage
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF0B0F1A))
                .clickable(role = Role.Button, onClickLabel = if (playing) "Pause video" else "Play video") { togglePlay() },
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(videoUri)
                        setOnPreparedListener { mp ->
                            mediaPlayerRef = mp
                            durationMs = mp.duration.coerceAtLeast(1)
                            mp.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
                            // Show crisp opening frame immediately instead of black box
                            seekTo(1200)
                        }
                        setOnCompletionListener {
                            playing = false
                            positionMs = durationMs
                            onVideoWatched()
                        }
                        videoViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Subtle vignette + Play overlay when paused
            if (!playing) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.45f)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(NovaTheme.colors.cta)
                            .padding(horizontal = 22.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(NovaIcons.Play, null, tint = NovaTheme.colors.onCta, modifier = Modifier.size(22.dp))
                        Text(
                            if (positionMs > 2000 && positionMs < durationMs - 1000) "Resume briefing" else "Watch HD briefing",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = NovaTheme.colors.onCta,
                        )
                    }
                }
            }
        }

        // Player Controls & Scrubber
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Slider(
                value = (positionMs.toFloat() / durationMs.coerceAtLeast(1)).coerceIn(0f, 1f),
                onValueChange = { frac ->
                    userDragging = true
                    positionMs = (frac * durationMs).toInt()
                },
                onValueChangeFinished = {
                    videoViewRef?.seekTo(positionMs)
                    userDragging = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = NovaTheme.colors.cta,
                    activeTrackColor = NovaTheme.colors.cta,
                    inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                ),
                modifier = Modifier.fillMaxWidth().height(28.dp),
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = togglePlay,
                        shape = CircleShape,
                        color = NovaTheme.colors.cta,
                        modifier = Modifier.height(36.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                if (playing) NovaIcons.Minus else NovaIcons.Play,
                                contentDescription = if (playing) "Pause" else "Play",
                                tint = NovaTheme.colors.onCta,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                if (playing) "Pause" else "Play",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = NovaTheme.colors.onCta,
                            )
                        }
                    }
                    Surface(
                        onClick = { seekDelta(-10_000) },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Text("-10s", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                    Surface(
                        onClick = { seekDelta(10_000) },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Text("+10s", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${formatVideoTime(positionMs)} / ${formatVideoTime(durationMs)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.82f),
                    )
                    Surface(
                        onClick = {
                            muted = !muted
                            mediaPlayerRef?.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.size(36.dp).semantics { contentDescription = if (muted) "Unmute" else "Mute" },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (muted) NovaIcons.Close else NovaIcons.Volume,
                                null,
                                tint = if (muted) Color(0xFFFF8A65) else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Horizontally scrollable tappable chapter pills
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 4.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TrainingChapters.forEachIndexed { idx, ch ->
                    val selected = idx == activeChapterIdx
                    FilterChip(
                        selected = selected,
                        onClick = {
                            videoViewRef?.let { vv ->
                                vv.seekTo(ch.startMs)
                                positionMs = ch.startMs
                                if (!vv.isPlaying) {
                                    vv.start()
                                    playing = true
                                }
                            }
                        },
                        label = {
                            Text(
                                ch.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.White.copy(alpha = 0.08f),
                            labelColor = Color.White.copy(alpha = 0.85f),
                            selectedContainerColor = NovaTheme.colors.cta,
                            selectedLabelColor = NovaTheme.colors.onCta,
                        ),
                        border = null,
                        modifier = Modifier.height(32.dp),
                    )
                }
            }
        }
    }
}

private fun formatVideoTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
