/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.storage

import java.net.Inet4Address
import java.net.UnknownHostException
import jcifs.context.SingletonContext
import jcifs.smb.SmbException
import jcifs.smb.SmbFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

// Поиск SMB-серверов в локальной сети: браузер сети и опрос имён NetBIOS по адресам подсети телефона (PhoneNetwork).
// Серверы приходят по одному, по мере ответа, могут повторяться. Вызовы jCIFS блокирующие — каждый на своём потоке, до
// PARALLELISM сразу; отмена сбора останавливает новые запросы, начатые доходят сами (таймауты jCIFS)
object LanSmbServerSearch {
    private const val PARALLELISM = 60

    private val dispatcher = Dispatchers.IO.limitedParallelism(PARALLELISM)

    fun search(addresses: List<Inet4Address>): Flow<LanSmbServer> =
        merge(getServersByComputerBrowserService(), getServersByScanningAddresses(addresses))
            .flowOn(dispatcher)

    // If a computer running recent Windows 10 is elected the master browser, it won't actually
    // provide the service to others (jCIFS-NG NetServerEnumIterator gets
    // ERROR_SERVICE_NOT_INSTALLED), as SMBv1 has been disabled. Windows now uses WS-Discovery, but
    // it doesn't have a good standalone Java implementation and Samba doesn't support it.
    // https://social.technet.microsoft.com/Forums/en-US/bd0af6aa-51ec-477a-8c81-888a4e60bd94/master-browser-service-broken-after-creator-update#2c6b9e65-da8a-4e41-a2cb-db086443ef87
    // https://docs.microsoft.com/en-nz/windows-server/storage/file-server/troubleshoot/smbv1-not-installed-by-default-in-windows
    private fun getServersByComputerBrowserService(): Flow<LanSmbServer> =
        channelFlow {
            launch {
                @Suppress("DEPRECATION")
                val lan = SmbFile("smb://")
                val domains = try {
                    lan.listFiles()
                } catch (e: SmbException) {
                    e.printStackTrace()
                    return@launch
                }
                val nameServiceClient = SingletonContext.getInstance().nameServiceClient
                for (domain in domains) {
                    launch {
                        val servers = try {
                            domain.listFiles()
                        } catch (e: SmbException) {
                            e.printStackTrace()
                            return@launch
                        }
                        for (server in servers) {
                            launch {
                                // Drop the trailing slash
                                val host = server.name.dropLast(1)
                                val address = try {
                                    nameServiceClient.getByName(host).toInetAddress()
                                } catch (e: UnknownHostException) {
                                    e.printStackTrace()
                                    return@launch
                                }
                                send(LanSmbServer(host, address))
                            }
                        }
                    }
                }
            }
        }

    private fun getServersByScanningAddresses(addresses: List<Inet4Address>): Flow<LanSmbServer> =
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
                        send(LanSmbServer(host, address))
                    }
                }
            }
        }
}
