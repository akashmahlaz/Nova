@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.feature

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.nova.admin.data.*
import com.nova.admin.data.Broadcast as SentBroadcast
import com.nova.admin.navigation.*
import com.nova.admin.navigation.Broadcast
import com.nova.admin.platform.DeskWatcher
import com.nova.admin.platform.Notifier
import com.nova.admin.platform.Phone
import com.nova.admin.ui.components.*
import com.nova.admin.ui.icons.NovaIcons
import com.nova.admin.ui.theme.Brand
import com.nova.admin.ui.theme.scheme
import com.nova.admin.ui.theme.type
import java.time.ZoneId

internal fun signOutAndLeave(nav: Navigator) {
    CallLog.launch { Api.signOut() }
    DeskWatcher.stop()
    CallDraft.reset()
    nav.reset(Welcome)
}

