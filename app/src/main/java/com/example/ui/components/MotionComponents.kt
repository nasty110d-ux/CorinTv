package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated

/**
 * Tactile spring press-scale micro-interaction for cards and primary CTAs.
 */
fun Modifier.springClickable(
    pressedScale: Float = 0.96f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "spring_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}

/**
 * Smooth dark-glass obsidian shimmer brush for loading skeletons.
 */
@Composable
fun rememberObsidianShimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "obsidian_shimmer")
    val offset by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    return Brush.linearGradient(
        colors = listOf(
            ObsidianSurface,
            ObsidianSurfaceElevated.copy(alpha = 0.95f),
            Color.White.copy(alpha = 0.08f),
            ObsidianSurfaceElevated.copy(alpha = 0.95f),
            ObsidianSurface
        ),
        start = Offset(offset, 0f),
        end = Offset(offset + 340f, 180f)
    )
}

@Composable
fun ObsidianShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp
) {
    val brush = rememberObsidianShimmerBrush()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}

/**
 * Modern obsidian shimmer skeleton for the Home screen while catalogs load.
 */
@Composable
fun HomeLoadingSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Hero skeleton
        ObsidianShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(390.dp),
            cornerRadius = 0.dp
        )
        // Category pills skeleton
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(4) {
                ObsidianShimmerBox(
                    modifier = Modifier
                        .width(148.dp)
                        .height(64.dp),
                    cornerRadius = 16.dp
                )
            }
        }
        // Poster rail skeleton
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ObsidianShimmerBox(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .width(150.dp)
                    .height(22.dp),
                cornerRadius = 8.dp
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(5) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ObsidianShimmerBox(
                            modifier = Modifier
                                .width(132.dp)
                                .aspectRatio(0.67f),
                            cornerRadius = 14.dp
                        )
                        ObsidianShimmerBox(
                            modifier = Modifier
                                .width(98.dp)
                                .height(14.dp),
                            cornerRadius = 6.dp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Shimmer placeholder grid for Search and Explore screens.
 */
@Composable
fun PosterGridShimmer(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        repeat(3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(3) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ObsidianShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.67f),
                            cornerRadius = 14.dp
                        )
                        ObsidianShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(12.dp),
                            cornerRadius = 6.dp
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
