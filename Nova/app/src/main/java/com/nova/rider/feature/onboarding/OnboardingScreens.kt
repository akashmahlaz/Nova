package com.nova.rider.feature.onboarding

import androidx.compose.foundation.layout.heightIn
import com.nova.rider.feature.common.readableWidth
import android.app.Activity
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.nova.designsystem.components.NovaButton
import com.nova.designsystem.components.NovaShape
import com.nova.designsystem.components.ShapeBadge
import com.nova.designsystem.icons.NovaIcons
import com.nova.designsystem.theme.NovaPalette
import com.nova.designsystem.theme.NovaTheme
import com.nova.rider.R
import com.nova.rider.data.auth.NovaApi
import com.nova.rider.data.auth.OnboardingPreview
import com.nova.rider.data.trip.TripFormat
import com.nova.rider.navigation.Login
import com.nova.rider.navigation.Navigator
import com.nova.rider.navigation.Onboarding2
import com.nova.rider.navigation.Onboarding3
import com.nova.rider.navigation.Welcome

/**
 * Shared responsive onboarding layout:
 * - Wordmark + Skip top-bar
 * - Flexible auto-scaling illustration container (`weight(1f)`) that dynamically scales
 *   on devices with 3-button navigation bars or compact heights without clipping
 * - Progress indicator, title, body, and un-shrinkable Material 3 Expressive CTA row
 */
@Composable
private fun OnboardingLayout(
    background: Color,
    accent: Color,
    step: Int,
    title: String,
    body: String,
    bodyColor: Color,
    inactiveDot: Color,
    onSkip: (() -> Unit)?,
    illustration: @Composable BoxScope.() -> Unit,
    bottom: @Composable () -> Unit,
) {
    val view = LocalView.current

    // Ensure dark system status bar icons on light onboarding backgrounds
    if (!view.isInEditMode) {
        DisposableEffect(Unit) {
            val window = (view.context as? Activity)?.window
            val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
            val prevLightStatus = insetsController?.isAppearanceLightStatusBars ?: true
            insetsController?.isAppearanceLightStatusBars = true
            onDispose {
                insetsController?.isAppearanceLightStatusBars = prevLightStatus
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(background)
            .readableWidth()
            .navigationBarsPadding(),
    ) {
        // Top Bar sits cleanly below the status bar icons
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 24.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "nova",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                modifier = Modifier.weight(1f),
            )
            if (onSkip != null) {
                TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(
                        "Skip",
                        color = accent,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
                    )
                }
            } else {
                Spacer(Modifier.heightIn(min = 44.dp))
            }
        }

        // Responsive Illustration Canvas (auto-scales via weight and BoxWithConstraints)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val scale = (maxHeight / 390.dp).coerceIn(0.65f, 1.05f)
            Box(
                Modifier
                    .size(390.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    },
                content = illustration,
            )
        }

        // Bottom Content Section: Fixed natural height, guaranteed never squished
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Step Dots
            Row(
                Modifier.semantics { contentDescription = "Step ${step + 1} of 3" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(3) { i ->
                    val w by animateDpAsState(
                        if (i == step) 28.dp else 8.dp,
                        MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "dot",
                    )
                    Box(
                        Modifier
                            .height(8.dp)
                            .width(w.coerceAtLeast(0.dp))
                            .clip(CircleShape)
                            .background(if (i == step) accent else inactiveDot),
                    )
                }
            }

            // Headline
            Text(
                title,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.Bold,
                    lineHeight = 38.sp,
                ),
            )

            // Subtitle Body
            Text(
                body,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                ),
                color = bodyColor,
            )

            Spacer(Modifier.height(10.dp))

            // Action Row
            bottom()
        }
    }
}

/**
 * Material 3 Expressive Action Button:
 * Preserves the exact icon and colored container design, but enforces a rock-solid,
 * un-shrinkable 64dp height and proportional width so it never squashes on Samsung navigation bars.
 */
@Composable
private fun NextFab(
    onClick: () -> Unit,
    container: Color,
    round: Boolean,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(
            shape = if (round) CircleShape else RoundedCornerShape(24.dp),
            pressedShape = RoundedCornerShape(18.dp),
        ),
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = Color.White),
        modifier = modifier
            .heightIn(min = 64.dp)
            .widthIn(min = if (round) 64.dp else 84.dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp, pressedElevation = 6.dp),
    ) {
        Icon(
            NovaIcons.ArrowRight,
            contentDescription = "Next",
            modifier = Modifier.size(28.dp),
        )
    }
}

/** Floating info chip used inside illustrations. */
@Composable
private fun FloatChip(modifier: Modifier, height: Dp = 52.dp, content: @Composable () -> Unit) {
    Surface(modifier = modifier.height(height), shape = CircleShape, color = Color.White, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 8.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

private var cachedOnboardingPreview: Pair<String, OnboardingPreview>? = null

@Composable
private fun rememberOnboardingPreview(): OnboardingPreview? {
    val country = java.util.Locale.getDefault().country
    var preview by remember(country) {
        mutableStateOf(cachedOnboardingPreview?.takeIf { it.first == country }?.second)
    }
    LaunchedEffect(country) {
        if (preview == null && country.isNotBlank()) {
            runCatching { NovaApi.onboardingPreview(country) }.onSuccess {
                cachedOnboardingPreview = country to it
                preview = it
            }
        }
    }
    return preview
}

@Composable
fun Onboarding1Screen(nav: Navigator) {
    val accent = MaterialTheme.colorScheme.primary
    val preview = rememberOnboardingPreview()
    OnboardingLayout(
        background = MaterialTheme.colorScheme.surface,
        accent = accent,
        step = 0,
        title = "Your ride,\ntwo taps away.",
        body = "Electric, Go, Comfort or XL — see the fare upfront and pick what fits your day.",
        bodyColor = MaterialTheme.colorScheme.onSurfaceVariant,
        inactiveDot = MaterialTheme.colorScheme.outlineVariant,
        onSkip = { nav.go(Welcome) },
        illustration = {
            Box(Modifier.offset(34.dp, 36.dp).size(322.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer))
            ShapeBadge(NovaShape.Cookie, 200.dp, accent, Modifier.offset(95.dp, 96.dp))
            Image(
                painter = painterResource(id = R.drawable.car_onboarding_sedan),
                contentDescription = "Nova ride vehicle",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .offset(58.dp, 122.dp)
                    .size(width = 274.dp, height = 148.dp),
            )
            FloatChip(Modifier.offset(22.dp, 66.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                    Icon(NovaIcons.Clock, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                }
                Text("Pickup in 3 min", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            }
            Row(
                Modifier.align(Alignment.TopEnd).offset((-18).dp, 302.dp).heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp)).background(NovaPalette.Ink).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(NovaTheme.colors.volt))
                val comfort = preview?.options?.find { it.productId == "comfort" } ?: preview?.options?.firstOrNull()
                val comfortLabel = if (comfort != null && preview?.currency != null) {
                    "${comfort.name} · ${TripFormat.money(comfort.fareCents, preview.currency)}"
                } else {
                    "Comfort · Upfront fare"
                }
                Text(comfortLabel, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            }
            ShapeBadge(NovaShape.Burst, 56.dp, NovaTheme.colors.coralBright, Modifier.align(Alignment.TopEnd).offset((-44).dp, 50.dp))
        },
        bottom = {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = { nav.go(Login) },
                    modifier = Modifier.heightIn(min = 52.dp),
                ) {
                    Text(
                        "I have an account",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        ),
                    )
                }
                NextFab(
                    onClick = { nav.go(Onboarding2) },
                    container = accent,
                    round = false,
                )
            }
        },
    )
}

@Composable
fun Onboarding2Screen(nav: Navigator) {
    val accent = MaterialTheme.colorScheme.tertiary
    OnboardingLayout(
        background = Color(0xFFFFF8F6),
        accent = accent,
        step = 1,
        title = "Safe from\ndoor to door.",
        body = "A PIN for every pickup, live trip sharing and one-tap SOS that connects you to emergency services.",
        bodyColor = Color(0xFF53433F),
        inactiveDot = Color(0xFFD8C2BC),
        onSkip = { nav.go(Welcome) },
        illustration = {
            ShapeBadge(NovaShape.Sunny, 330.dp, MaterialTheme.colorScheme.tertiaryContainer, Modifier.offset(30.dp, 32.dp))
            Box(Modifier.offset(115.dp, 116.dp).size(160.dp).clip(RoundedCornerShape(56.dp)).background(accent), contentAlignment = Alignment.Center) {
                Icon(NovaIcons.ShieldCheck, null, tint = Color.White, modifier = Modifier.size(84.dp))
            }
            Surface(Modifier.offset(20.dp, 60.dp), shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 6.dp) {
                Row(Modifier.padding(start = 10.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(12.dp)).background(NovaPalette.Ink).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text("4821", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    }
                    Text("Trip PIN", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            FloatChip(Modifier.align(Alignment.TopEnd).offset((-16).dp, 296.dp), height = 56.dp) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Text("M", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Black, fontSize = 14.sp)
                }
                Text("Live trip shared with Mum", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        },
        bottom = {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = { nav.back() },
                    modifier = Modifier.heightIn(min = 52.dp),
                ) {
                    Text(
                        "Back",
                        color = Color(0xFF53433F),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        ),
                    )
                }
                NextFab(
                    onClick = { nav.go(Onboarding3) },
                    container = accent,
                    round = true,
                )
            }
        },
    )
}

@Composable
fun Onboarding3Screen(nav: Navigator) {
    val green = NovaTheme.colors.onboardingGreen
    val preview = rememberOnboardingPreview()
    OnboardingLayout(
        background = Color(0xFFF4FBF4),
        accent = green,
        step = 2,
        title = "Pay your way.\nNo surprises.",
        body = "Pay with a saved card. The price you see is the price you pay.",
        bodyColor = Color(0xFF404943),
        inactiveDot = Color(0xFFBFC9C1),
        onSkip = null,
        illustration = {
            ShapeBadge(NovaShape.Burst, 320.dp, NovaTheme.colors.successContainer, Modifier.offset(28.dp, 40.dp))
            Column(Modifier.offset(48.dp, 110.dp).width(270.dp).rotate(-4f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PayCard(RoundedCornerShape(28.dp, 28.dp, 8.dp, 8.dp), Color.White) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(green), contentAlignment = Alignment.Center) {
                        Icon(NovaIcons.Wallet, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Text("Fare held, not charged", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    Icon(NovaIcons.Check, null, tint = green, modifier = Modifier.size(22.dp))
                }
                PayCard(RoundedCornerShape(8.dp), Color.White) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                        Icon(NovaIcons.Card, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                    }
                    Text("Saved card", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                }
                PayCard(RoundedCornerShape(8.dp, 8.dp, 28.dp, 28.dp), NovaPalette.Ink) {
                    ShapeBadge(NovaShape.Burst, 40.dp, NovaTheme.colors.volt)
                    Text("Upfront price", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                    val sample = preview?.options?.find { it.productId == "xl" } ?: preview?.options?.lastOrNull()
                    val upfrontLabel = if (sample != null && preview?.currency != null) {
                        TripFormat.money(sample.fareCents, preview.currency)
                    } else {
                        "Locked"
                    }
                    Text(
                        upfrontLabel,
                        color = NovaTheme.colors.volt,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        },
        bottom = {
            NovaButton(
                text = "Get started",
                onClick = { nav.go(Welcome) },
                height = 64.dp,
                trailingIcon = NovaIcons.ArrowRight,
                colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = Color.White),
                textStyle = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        },
    )
}

@Composable
private fun PayCard(shape: RoundedCornerShape, color: Color, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth().heightIn(min = 64.dp), shape = shape, color = color, shadowElevation = if (color == Color.White) 3.dp else 0.dp) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}
