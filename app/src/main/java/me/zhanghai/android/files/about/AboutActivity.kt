/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.about

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.ui.theme.MftlrsTheme

// The container of AboutScreen: the app bar with the title and the up button from AboutScreenState.
// System bar insets are applied by Scaffold and TopAppBar.
class AboutActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MftlrsTheme {
                AboutRoot()
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AboutRoot() {
        val state = rememberAboutScreenState()
        // Each page scrolls on its own, so the app bar starts unlifted on every page.
        val scrollBehavior = key(state.titleRes) {
            TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
        }

        BackHandler(enabled = state.canGoBack) { state.back() }

        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(state.titleRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { if (!state.back()) finish() }) {
                            Icon(
                                painter = painterResource(
                                    androidx.appcompat.R.drawable.abc_ic_ab_back_material
                                ),
                                contentDescription = stringResource(
                                    androidx.appcompat.R.string.abc_action_bar_up_description
                                ),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    scrollBehavior = scrollBehavior,
                )
            },
            containerColor = MaterialTheme.colorScheme.surface,
        ) { padding ->
            AboutScreen(
                state = state,
                modifier = Modifier.padding(padding),
            )
        }
    }
}
