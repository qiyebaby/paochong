package com.running.studio;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import org.mariadb.jdbc.Configuration;
import org.mariadb.jdbc.util.ConfigurableSocketFactory;
import org.newsclub.net.unix.AFUNIXSocket;
import org.newsclub.net.unix.AFUNIXSocketAddress;

/**
 * 仅云端测试用：云端 TCP 策略拦截 JDBC 直连时，经 Unix socket 连 MariaDB。
 * socket 路径由环境变量 STUDIO_TEST_DB_SOCKET 指定；本地 MySQL 测试不需要它。
 */
public class UnixSockFactory extends ConfigurableSocketFactory {
    @Override public void setConfiguration(Configuration configuration, String host) {}

    @Override public Socket createSocket() throws IOException {
        String path = System.getenv("STUDIO_TEST_DB_SOCKET");
        if (path == null || path.isBlank()) path = System.getProperty("STUDIO_TEST_DB_SOCKET", "");
        AFUNIXSocket socket = AFUNIXSocket.newInstance();
        socket.connect(AFUNIXSocketAddress.of(new File(path)));
        return socket;
    }
    @Override public Socket createSocket(String host, int port) throws IOException { return createSocket(); }
    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException { return createSocket(); }
    @Override public Socket createSocket(InetAddress host, int port) throws IOException { return createSocket(); }
    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException { return createSocket(); }
}
