package com.pavo.gamebooster;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

/**
 * Local endpoint probe adapted from Shizuku's AdbMdns (Apache-2.0).
 * Modified by Pavo contributors. See THIRD_PARTY_NOTICES and LICENSES.
 */
final class AdbEndpointProbe {
    private AdbEndpointProbe() {}

    /**
     * Shizuku's probe semantics: if binding succeeds, the port is free;
     * IOException means another local listener already owns the loopback port.
     */
    static boolean isLoopbackPortOccupied(int port) {
        if (port < 1 || port > 65535) return false;
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress("127.0.0.1", port), 1);
            return false;
        } catch (IOException occupied) {
            return true;
        }
    }
}
