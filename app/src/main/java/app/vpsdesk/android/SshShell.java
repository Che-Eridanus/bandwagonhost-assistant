package app.vpsdesk.android;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;

final class SshShell implements AutoCloseable {
    private volatile boolean closed;
    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile OutputStream input;

    int run(Login login, byte[] privateKey, HostPin pin, int columns, int rows, Runnable authenticated, Runnable connected,
            Output receiver) throws JSchException, IOException, InterruptedException {
        JSch client = new JSch();
        client.setHostKeyRepository(new PinnedHostKey(pin));
        try {
            if (privateKey != null) {
                client.addIdentity("VPS Desk", privateKey, null, login.secret());
            }
            Session connection = client.getSession(login.username(), login.host(), login.port());
            session = connection;
            connection.setConfig("StrictHostKeyChecking", "yes");
            if (privateKey == null) {
                connection.setConfig("PreferredAuthentications", "password,keyboard-interactive");
                connection.setPassword(login.secret());
            } else {
                connection.setConfig("PreferredAuthentications", "publickey");
            }
            connection.setServerAliveInterval(20_000);
            connection.setServerAliveCountMax(3);
            if (closed) {
                return -1;
            }
            connection.connect(12_000);
            if (!closed) {
                authenticated.run();
            }
            Arrays.fill(login.secret(), (byte) 0);
            if (privateKey != null) {
                Arrays.fill(privateKey, (byte) 0);
                client.removeAllIdentity();
            }
            if (closed) {
                return -1;
            }
            ChannelShell shell = (ChannelShell) connection.openChannel("shell");
            channel = shell;
            shell.setPtyType("xterm-256color", columns, rows, 0, 0);
            InputStream output = shell.getInputStream();
            input = shell.getOutputStream();
            shell.connect(12_000);
            connected.run();
            byte[] buffer = new byte[8192];
            int count;
            while (!closed && (count = output.read(buffer)) != -1) {
                receiver.accept(buffer, count);
            }
            return shell.getExitStatus();
        } finally {
            close();
            Arrays.fill(login.secret(), (byte) 0);
            if (privateKey != null) {
                Arrays.fill(privateKey, (byte) 0);
                client.removeAllIdentity();
            }
        }
    }

    void send(byte[] data) throws IOException {
        OutputStream stream = input;
        if (!closed && stream != null) {
            stream.write(data);
            stream.flush();
        }
    }

    void resize(int columns, int rows) {
        ChannelShell shell = channel;
        if (!closed && shell != null) {
            shell.setPtySize(columns, rows, 0, 0);
        }
    }

    @Override public void close() {
        closed = true;
        Session connection = session;
        if (connection != null) {
            connection.disconnect();
        }
    }

    record Login(String host, int port, String username, byte[] secret) {}

    interface Output {
        void accept(byte[] bytes, int length) throws InterruptedException;
    }

    interface HostPin {
        int verify(String keyType, String fingerprint);
    }

    private record PinnedHostKey(HostPin pin) implements HostKeyRepository {
        @Override public int check(String host, byte[] key) {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(key);
                String fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash);
                return pin.verify(new HostKey(host, key).getType(), fingerprint);
            } catch (JSchException error) {
                return HostKeyRepository.NOT_INCLUDED;
            } catch (NoSuchAlgorithmException error) {
                throw new IllegalStateException(error);
            }
        }

        @Override public void add(HostKey key, UserInfo user) {}
        @Override public void remove(String host, String type) {}
        @Override public void remove(String host, String type, byte[] key) {}
        @Override public String getKnownHostsRepositoryID() { return "VPS Desk"; }
        @Override public HostKey[] getHostKey() { return new HostKey[0]; }
        @Override public HostKey[] getHostKey(String host, String type) { return new HostKey[0]; }
    }
}
