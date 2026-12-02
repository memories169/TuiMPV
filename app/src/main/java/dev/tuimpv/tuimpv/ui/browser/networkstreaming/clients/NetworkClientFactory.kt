package dev.tuimpv.tuimpv.ui.browser.networkstreaming.clients

import dev.tuimpv.tuimpv.domain.network.NetworkConnection
import dev.tuimpv.tuimpv.domain.network.NetworkProtocol

object NetworkClientFactory {
  fun createClient(connection: NetworkConnection): NetworkClient =
    when (connection.protocol) {
      NetworkProtocol.SMB -> SmbClient(connection)
      NetworkProtocol.FTP -> FtpClient(connection)
      NetworkProtocol.WEBDAV -> WebDavClient(connection)
    }
}
