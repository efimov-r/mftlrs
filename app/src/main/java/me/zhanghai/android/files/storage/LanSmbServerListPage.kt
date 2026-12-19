/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsNavigationArrow
import me.zhanghai.android.files.ui.compose.MftlrsRefreshIcon
import me.zhanghai.android.files.ui.compose.MftlrsTextRow
import me.zhanghai.android.files.ui.compose.rememberMftlrsRefreshWork
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.MFTLRS_SECTION_DIVIDER_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING

private val BOTTOM_PADDING = 8.dp

// «Добавить хранилище» → SMB: сверху — к какой сети подключён телефон и где ищем (PhoneNetwork), «Добавить вручную»
// (не съезжает, пока находятся серверы), под ней серверы из локальной сети (NetBIOS и mDNS) — имя и адрес, тап — форма
// с этим хостом и портом, в конце — «Обновить»: заново проверить сеть и искать. Поиск — сразу при открытии; пока идёт —
// значок «Обновить» крутится, тап — стоп. При смене сети сама не обновляется (владелец)
@Parcelize
internal data object LanSmbServerListPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.storage_add_lan_smb_server_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    @Composable
    override fun MftlrsPageScope.Content() {
        val viewModel = viewModel { LanSmbServerSearchViewModel() }
        val state by viewModel.state.collectAsState()
        val listState = rememberMftlrsPageObject("list") { LazyListState() } // переживает переезд панель ↔ диалог

        LanSmbServerListPageContent(
            networkTexts = state.network?.let { phoneNetworkTexts(it) }.orEmpty(),
            servers = state.servers,
            isSearching = state.isSearching,
            // Есть адрес — есть где искать (PhoneNetwork.searchAddresses); остановили — до конца не дошли
            isNotFoundShown = state.network?.address != null && !state.isStopped,
            listState = listState,
            isWide = isWide,
            bottomInset = contentPadding.calculateBottomPadding(),
            onAddManually = { open(SmbServerPage()) },
            onServerClick = { open(SmbServerPage(host = it.host, port = it.port)) },
            onRefresh = viewModel::search,
            onStop = viewModel::stop,
        )
    }
}

// Что видно о сети телефона: главный текст, большая сеть, строгий частный DNS
@Composable
private fun phoneNetworkTexts(network: PhoneNetwork): List<String> {
    val subnet = network.subnet?.toString().orEmpty()
    val address = network.address?.hostAddress.orEmpty()
    val main = when (network.type) {
        PhoneNetworkType.WIFI, PhoneNetworkType.ETHERNET -> when {
            network.isLanThroughVpn -> stringResource(R.string.storage_add_lan_smb_server_network_vpn_intercepts)
            network.type == PhoneNetworkType.ETHERNET ->
                stringResource(R.string.storage_add_lan_smb_server_network_ethernet, subnet, address)
            network.isVpnActive -> stringResource(R.string.storage_add_lan_smb_server_network_vpn_bypass, subnet)
            else -> stringResource(R.string.storage_add_lan_smb_server_network_wifi, subnet, address)
        }
        PhoneNetworkType.HOTSPOT -> stringResource(R.string.storage_add_lan_smb_server_network_hotspot, subnet)
        PhoneNetworkType.MOBILE -> stringResource(R.string.storage_add_lan_smb_server_network_mobile)
        PhoneNetworkType.NONE -> stringResource(R.string.storage_add_lan_smb_server_network_none)
        PhoneNetworkType.UNKNOWN -> stringResource(R.string.storage_add_lan_smb_server_network_unknown, address)
    }
    return buildList {
        add(main)
        if (network.subnet?.isLarge == true) {
            add(stringResource(R.string.storage_add_lan_smb_server_network_large, subnet))
        }
        val dnsServer = network.privateDnsServerName
        if (dnsServer != null && network.type != PhoneNetworkType.NONE) {
            add(stringResource(R.string.storage_add_lan_smb_server_network_private_dns, dnsServer))
        }
    }
}

@Composable
private fun LanSmbServerListPageContent(
    networkTexts: List<String>, // пусто — сеть ещё проверяется
    servers: List<LanSmbServer>,
    isSearching: Boolean,
    isNotFoundShown: Boolean, // пустой список после поиска — «не найдены»: только если искали и дошли до конца
    listState: LazyListState,
    isWide: Boolean,
    bottomInset: Dp, // под панель навигации: прокрутка уходит под неё
    onAddManually: () -> Unit,
    onServerClick: (LanSmbServer) -> Unit,
    onRefresh: () -> Unit,
    onStop: () -> Unit,
) {
    Column(modifier = if (isWide) Modifier else Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            state = listState,
            contentPadding = PaddingValues(bottom = BOTTOM_PADDING + bottomInset),
        ) {
            if (networkTexts.isNotEmpty()) {
                item(key = "network") {
                    Column(
                        modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        networkTexts.forEach { StatusText(it, hasPadding = false) }
                    }
                }
            }
            item(key = "manual") {
                ServerListRow(
                    text = stringResource(R.string.storage_add_lan_smb_server_add),
                    supportingText = stringResource(R.string.storage_add_lan_smb_server_add_summary),
                    iconRes = R.drawable.add_icon_white_24dp,
                    onClick = onAddManually,
                )
            }
            item(key = "divider") {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = MFTLRS_SECTION_DIVIDER_GAP),
                )
            }
            items(servers, key = { "server/${it.address}" }) { server -> // имя может смениться: mDNS → NetBIOS
                ServerListRow(
                    text = server.name,
                    supportingText = server.address,
                    iconRes = R.drawable.computer_icon_white_24dp,
                    onClick = { onServerClick(server) },
                )
            }
            item(key = "status") {
                // Одна строка «Обновить» и во время поиска, и после: значок докручивает, строка не прыгает
                Column {
                    if (!isSearching && servers.isEmpty() && isNotFoundShown) {
                        StatusText(stringResource(R.string.storage_add_lan_smb_server_empty))
                    }
                    RefreshRow(isSearching, onRefresh, onStop)
                }
            }
        }
    }
}

@Composable
private fun ServerListRow(text: String, supportingText: String, @DrawableRes iconRes: Int, onClick: () -> Unit) {
    MftlrsTextRow(
        text = text,
        onClick = onClick,
        supportingText = supportingText,
        leading = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailing = { MftlrsNavigationArrow() },
    )
}

// «Обновить» сам показывает поиск (MftlrsRefreshWork): пока ищем — значок крутится, строка — «Остановить» с подписью
// «Поиск…», тап — стоп (не раньше 0,7 с); кончился — значок докручивает, строка снова «Обновить»
@Composable
private fun RefreshRow(isSearching: Boolean, onRefresh: () -> Unit, onStop: () -> Unit) {
    val work = rememberMftlrsRefreshWork(isSearching)
    val searchingSummary = stringResource(R.string.storage_add_lan_smb_server_searching_summary)
    val refreshSummary = stringResource(R.string.storage_add_lan_smb_server_refresh_summary)

    MftlrsTextRow(
        text = stringResource(if (isSearching) R.string.stop else R.string.refresh),
        onClick = { work.click(onRefresh, onStop) },
        supportingText = if (isSearching) searchingSummary else refreshSummary,
        otherSupportingTexts = listOf(searchingSummary, refreshSummary),
        leading = { MftlrsRefreshIcon(work, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

@Composable
private fun StatusText(text: String, hasPadding: Boolean = true) {
    Text(
        text = text,
        modifier = if (hasPadding) {
            Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = MFTLRS_SECTION_DIVIDER_GAP)
        } else {
            Modifier
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

// Идёт поиск в Wi-Fi, два сервера уже найдены
@PreviewLightDark
@Composable
private fun LanSmbServerListPageSearchingPreview() {
    PagePreview(title = stringResource(R.string.storage_add_lan_smb_server_title), isDialog = false, hasBack = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            LanSmbServerListPageContent(
                networkTexts = listOf(
                    stringResource(R.string.storage_add_lan_smb_server_network_wifi, "192.168.1.0/24", "192.168.1.5"),
                ),
                servers = listOf(
                    LanSmbServer(name = "NAS", address = "192.168.1.10", host = "nas.local", port = null),
                    LanSmbServer(name = "DESKTOP-PC", address = "192.168.1.23", host = "DESKTOP-PC", port = null),
                ),
                isSearching = true,
                isNotFoundShown = true,
                listState = rememberLazyListState(),
                isWide = false,
                bottomInset = 0.dp,
                onAddManually = {},
                onServerClick = {},
                onRefresh = {},
                onStop = {},
            )
        }
    }
}

// Только мобильная сеть: искать негде
@PreviewLightDark
@Composable
private fun LanSmbServerListPageMobilePreview() {
    PagePreview(title = stringResource(R.string.storage_add_lan_smb_server_title), isDialog = true, hasBack = true) {
        Box(modifier = Modifier.heightIn(max = PAGE_PREVIEW_FULL_HEIGHT)) {
            LanSmbServerListPageContent(
                networkTexts = listOf(stringResource(R.string.storage_add_lan_smb_server_network_mobile)),
                servers = emptyList(),
                isSearching = false,
                isNotFoundShown = false,
                listState = rememberLazyListState(),
                isWide = true,
                bottomInset = 0.dp,
                onAddManually = {},
                onServerClick = {},
                onRefresh = {},
                onStop = {},
            )
        }
    }
}
