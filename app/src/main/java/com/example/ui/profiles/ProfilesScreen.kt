package com.example.ui.profiles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.core.model.UserProfileDoc
import com.example.ui.theme.AvatarAmber
import com.example.ui.theme.AvatarCyan
import com.example.ui.theme.AvatarGreen
import com.example.ui.theme.AvatarPink
import com.example.ui.theme.AvatarPurple
import com.example.ui.theme.AvatarWarm

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesScreen(
    profiles: List<UserProfileDoc>,
    activeProfileId: String,
    onSelectProfile: (String) -> Unit,
    onCreateProfile: (name: String, avatarKey: String, kidsMode: Boolean, pinCode: String?, autoDeleteHours: Long) -> Unit,
    onDeleteProfile: (String) -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val bgColor = MaterialTheme.colorScheme.background
    val onBgColor = MaterialTheme.colorScheme.onBackground
    val elevatedSurface = MaterialTheme.colorScheme.surfaceVariant

    var showAddDialog by remember { mutableStateOf(false) }
    var manageMode by remember { mutableStateOf(false) }
    var deleteConfirmProfile by remember { mutableStateOf<UserProfileDoc?>(null) }
    var pinPromptProfile by remember { mutableStateOf<UserProfileDoc?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Brand + Back Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.corintv_crimson_icon_1796791251208),
                    contentDescription = "CorinTv",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Row {
                    Text(
                        text = "Corin",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = onBgColor
                    )
                    Text(
                        text = "Tv",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = accent
                    )
                }
            }
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("profiles_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Close profiles",
                    tint = onBgColor
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (manageMode) "Manage profiles" else "Who's watching?",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                color = onBgColor,
                textAlign = TextAlign.Center
            )
            if (manageMode) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (profiles.size > 1) "Tap a profile to remove it" else "Add another profile before removing this one",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(32.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                profiles.forEach { profile ->
                    val isActive = profile.id == activeProfileId
                    val canDelete = manageMode && profiles.size > 1
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable {
                                if (canDelete) {
                                    deleteConfirmProfile = profile
                                } else if (!profile.pinCode.isNullOrBlank() && !isActive) {
                                    pinPromptProfile = profile
                                    pinInput = ""
                                    pinError = false
                                } else {
                                    onSelectProfile(profile.id)
                                    onBack()
                                }
                            }
                            .testTag("profile_tile_${profile.id}")
                    ) {
                        Box(modifier = Modifier.size(104.dp)) {
                            ProfileAvatarTile(
                                avatarKey = profile.avatarKey,
                                kidsMode = profile.kidsMode,
                                size = 104.dp,
                                cornerRadius = 22.dp,
                                borderColor = when {
                                    canDelete -> MaterialTheme.colorScheme.error
                                    isActive -> accent
                                    else -> Color.Transparent
                                }
                            )
                            if (canDelete) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.error)
                                        .border(2.dp, bgColor, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove ${profile.name}",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else if (isActive) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                        .border(2.dp, bgColor, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Active profile",
                                        tint = onAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            if (!profile.pinCode.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.72f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "PIN protected",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isActive) onBgColor else onBgColor.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (profile.kidsMode) {
                            Text(
                                text = "Kids",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent
                            )
                        }
                    }
                }

                // + Add profile tile
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable { showAddDialog = true }
                        .testTag("add_profile_tile")
                ) {
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(elevatedSurface)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add profile",
                            tint = onBgColor.copy(alpha = 0.75f),
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Add profile",
                        style = MaterialTheme.typography.titleSmall,
                        color = onBgColor.copy(alpha = 0.75f)
                    )
                }
            }

            if (profiles.size > 1) {
                Spacer(modifier = Modifier.height(38.dp))

                Surface(
                    onClick = { manageMode = !manageMode },
                    shape = RoundedCornerShape(50),
                    color = if (manageMode) accent else elevatedSurface,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("manage_profiles_button")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (manageMode) "Done" else "Manage profiles",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (manageMode) onAccent else onBgColor
                        )
                    }
                }
            }
        }
    }

    // Confirm delete profile dialog
    deleteConfirmProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmProfile = null },
            title = { Text("Remove ${target.name}?", fontWeight = FontWeight.Bold) },
            text = {
                Text("This removes the profile from your workspace. You can create a new one anytime.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProfile(target.id)
                        deleteConfirmProfile = null
                        if (profiles.size <= 2) manageMode = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Text("Remove", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmProfile = null }) { Text("Cancel") }
            }
        )
    }

    // PIN verification dialog
    pinPromptProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pinPromptProfile = null },
            title = { Text("Unlock ${target.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter this profile's PIN to continue.")
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter(Char::isDigit).take(6)
                            pinError = false
                        },
                        label = { Text("PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinError
                    )
                    if (pinError) {
                        Text(
                            text = "Incorrect PIN. Try again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pinInput == target.pinCode) {
                            onSelectProfile(target.id)
                            pinPromptProfile = null
                            onBack()
                        } else {
                            pinError = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                ) {
                    Text("Unlock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pinPromptProfile = null }) { Text("Cancel") }
            }
        )
    }

    // Add Profile Dialog
    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var kidsMode by remember { mutableStateOf(false) }
        var pin by remember { mutableStateOf("") }
        var selectedAvatar by remember { mutableStateOf("cyan_bot") }
        val avatarChoices = listOf("cyan_bot", "purple_face", "warm_face", "green_kids", "amber_film", "pink_face")

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Create profile", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Profile name") },
                        placeholder = { Text("e.g., Mei, Daniel, Kids") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Avatar style", style = MaterialTheme.typography.labelLarge)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        avatarChoices.forEach { key ->
                            ProfileAvatarTile(
                                avatarKey = key,
                                kidsMode = key == "green_kids",
                                size = 40.dp,
                                cornerRadius = 10.dp,
                                borderColor = if (selectedAvatar == key) accent else Color.Transparent,
                                modifier = Modifier.clickable { selectedAvatar = key }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Kids profile", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Family-friendly catalog filter",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = kidsMode, onCheckedChange = { kidsMode = it })
                    }
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Optional PIN lock (4 digits)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreateProfile(
                                name.trim(),
                                if (kidsMode) "green_kids" else selectedAvatar,
                                kidsMode,
                                pin.takeIf { it.length >= 4 },
                                48L
                            )
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                ) {
                    Text("Create", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun ProfileAvatarTile(
    avatarKey: String,
    kidsMode: Boolean = false,
    size: Dp = 40.dp,
    cornerRadius: Dp = 12.dp,
    borderColor: Color = Color.Transparent,
    modifier: Modifier = Modifier
) {
    val (bgStart, bgEnd, icon) = avatarVisual(avatarKey, kidsMode)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(listOf(bgStart, bgEnd)))
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(2.dp, borderColor, RoundedCornerShape(cornerRadius))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = "Profile avatar",
            tint = Color.White,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}

private fun avatarVisual(key: String, kidsMode: Boolean): Triple<Color, Color, ImageVector> {
    if (kidsMode || key == "green_kids") {
        return Triple(AvatarGreen, Color(0xFF1F6E2A), Icons.Rounded.ChildCare)
    }
    return when (key) {
        "purple_face" -> Triple(AvatarPurple, Color(0xFF42218A), Icons.Rounded.Face)
        "warm_face" -> Triple(AvatarWarm, Color(0xFF5D3A2B), Icons.Rounded.Face)
        "amber_film" -> Triple(AvatarAmber, Color(0xFF9C5E12), Icons.Rounded.Movie)
        "pink_face" -> Triple(AvatarPink, Color(0xFF8A224E), Icons.Rounded.Face)
        else -> Triple(AvatarCyan, Color(0xFF0A4B5C), Icons.Rounded.SmartToy)
    }
}
