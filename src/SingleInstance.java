import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;

/** Lets a second start of the app show the window that is already running with the same data. */
final class SingleInstance {
    private SingleInstance() {}

    /** Identifies a data folder. */
    static String key(Path data) {
        return Integer.toHexString(data.toAbsolutePath().normalize().toString().toLowerCase(java.util.Locale.ROOT).hashCode());
    }

    /** Returns false when another instance was asked to show itself. Otherwise runs the action for later starts. */
    static boolean claim(Path socket, Runnable show) {
        var address = UnixDomainSocketAddress.of(socket);
        try (var _ = SocketChannel.open(address)) {
            return false;
        } catch (IOException | UnsupportedOperationException exception) {
            // Nothing is listening, although a file can remain after a crash.
        }
        try {
            Files.deleteIfExists(socket);
            var server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
            server.bind(address);
            socket.toFile().deleteOnExit();
            Thread.ofPlatform().daemon().name("single-instance").start(() -> listen(server, show));
        } catch (IOException | UnsupportedOperationException exception) {
            // The app also works without this, so start normally.
        }
        return true;
    }

    private static void listen(ServerSocketChannel server, Runnable show) {
        try (server) {
            while (true) {
                server.accept().close();
                show.run();
            }
        } catch (IOException exception) {
            // Later starts open their own window.
        }
    }
}
