/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.storage

import android.os.Build
import java.net.Inet4Address
import java.net.UnknownHostException
import jcifs.context.SingletonContext
import jcifs.smb.SmbException
import jcifs.smb.SmbFile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import me.zhanghai.android.files.log.Logger

private val log = Logger("SmbSearch")

// Поиск SMB-серверов в локальной сети: браузер сети и опрос имён NetBIOS по адресам подсети телефона (PhoneNetwork),
// рядом на Android 14+ — mDNS (LanSmbMdnsSearch). Находки приходят по одной, по мере ответа, могут повторяться. Вызовы
// jCIFS блокирующие — каждый на своём потоке, до PARALLELISM сразу; отмена сбора останавливает новые запросы, начатые
// доходят сами (таймауты jCIFS). Поиск кончается с концом NetBIOS, mDNS останавливается вместе с ним
internal object LanSmbServerSearch {
    private const val PARALLELISM = 60

    private val MDNS_MIN_DURATION = 5.seconds // ответы mDNS — за 1–3 с, NetBIOS в маленькой сети кончается быстрее

    private val dispatcher = Dispatchers.IO.limitedParallelism(PARALLELISM)

    fun search(addresses: List<Inet4Address>): Flow<LanSmbServerFinding> =
        channelFlow {
            val start = TimeSource.Monotonic.markNow()
            val mdns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                launch { LanSmbMdnsSearch.search().collect { send(it) } }
            } else {
                null
            }
            merge(getServersByComputerBrowserService(), getServersByScanningAddresses(addresses))
                .flowOn(dispatcher)
                .collect { send(it) }
            if (mdns != null) {
                delay(MDNS_MIN_DURATION - start.elapsedNow())
                mdns.cancel()
            }
        }

    // If a computer running recent Windows 10 is elected the master browser, it won't actually
    // provide the service to others (jCIFS-NG NetServerEnumIterator gets
    // ERROR_SERVICE_NOT_INSTALLED), as SMBv1 has been disabled. Windows now uses WS-Discovery
    // (mftlrs: not supported yet — docs/ai/ideas.md, «WS-Discovery в поиске SMB»).
    // https://social.technet.microsoft.com/Forums/en-US/bd0af6aa-51ec-477a-8c81-888a4e60bd94/master-browser-service-broken-after-creator-update#2c6b9e65-da8a-4e41-a2cb-db086443ef87
    // https://docs.microsoft.com/en-nz/windows-server/storage/file-server/troubleshoot/smbv1-not-installed-by-default-in-windows
    private fun getServersByComputerBrowserService(): Flow<NetbiosSmbServer> =
        channelFlow {
            launch {
                @Suppress("DEPRECATION")
                val lan = SmbFile("smb://")
                val domains = try {
                    lan.listFiles()
                } catch (e: SmbException) {
                    log.d(e) { "Рабочие группы не получены от браузера сети" }
                    return@launch
                }
                val nameServiceClient = SingletonContext.getInstance().nameServiceClient
                for (domain in domains) {
                    launch {
                        val servers = try {
                            domain.listFiles()
                        } catch (e: SmbException) {
                            log.d(e) { "Серверы группы ${domain.name} не получены" }
                            return@launch
                        }
                        for (server in servers) {
                            launch {
                                // Drop the trailing slash
                                val host = server.name.dropLast(1)
                                val address = try {
                                    nameServiceClient.getByName(host).toInetAddress()
                                } catch (e: UnknownHostException) {
                                    log.d(e) { "Адрес сервера $host не найден" }
                                    return@launch
                                }
                                send(NetbiosSmbServer(host, address))
                            }
                        }
                    }
                }
            }
        }

    private fun getServersByScanningAddresses(addresses: List<Inet4Address>): Flow<NetbiosSmbServer> =
        channelFlow {
            launch {
                val nameServiceClient = SingletonContext.getInstance().nameServiceClient
                for (address in addresses) {
                    launch {
                        val nbtAddresses = try {
                            nameServiceClient.getNbtAllByAddress(address.hostAddress)
                        } catch (e: UnknownHostException) {
                            return@launch // молчит — обычное дело, в лог не пишем: адресов сотни
                        }
                        val host = nbtAddresses.firstOrNull()?.hostName ?: return@launch
                        send(NetbiosSmbServer(host, address))
                    }
                }
            }
        }
}
