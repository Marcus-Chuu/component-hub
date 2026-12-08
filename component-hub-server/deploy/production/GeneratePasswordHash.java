import java.io.Console;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

/** Offline BCrypt generator using the exact Spring Security libraries in the deployed Boot JAR. */
public class GeneratePasswordHash {
    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !Files.isRegularFile(Path.of(args[0]))) {
            throw new IllegalArgumentException("Usage: java GeneratePasswordHash.java /path/to/server.jar");
        }
        Console console = System.console();
        if (console == null) {
            throw new IllegalStateException("Run in an interactive terminal with JDK 21. Password input is hidden.");
        }
        char[] password = console.readPassword("Initial password (8-64 characters): ");
        char[] confirmation = console.readPassword("Confirm password: ");
        try {
            if (password == null || confirmation == null || !Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("Passwords do not match");
            }
            if (password.length < 8 || password.length > 64
                    || new String(password).getBytes(StandardCharsets.UTF_8).length > 72) {
                throw new IllegalArgumentException("Use 8-64 characters and at most 72 UTF-8 bytes");
            }
            console.printf("%s%n", encode(Path.of(args[0]), new String(password)));
        } finally {
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }

    static String encode(Path serverJar, String password) throws Exception {
        Path temporaryDirectory = Files.createTempDirectory("component-hub-bcrypt-");
        List<Path> libraries = new ArrayList<>();
        try {
            try (ZipFile jar = new ZipFile(serverJar.toFile())) {
                for (String prefix : List.of("spring-security-crypto-", "spring-jcl-")) {
                    var entries = jar.stream()
                            .filter(entry -> !entry.isDirectory()
                                    && entry.getName().startsWith("BOOT-INF/lib/" + prefix)
                                    && entry.getName().endsWith(".jar"))
                            .toList();
                    if (entries.size() != 1) {
                        throw new IllegalArgumentException("Expected one BOOT-INF/lib/" + prefix + "*.jar");
                    }
                    var entry = entries.getFirst();
                    Path library = temporaryDirectory.resolve(Path.of(entry.getName()).getFileName());
                    libraries.add(library);
                    try (var input = jar.getInputStream(entry)) {
                        Files.copy(input, library);
                    }
                }
            }
            URL[] urls = new URL[libraries.size()];
            for (int i = 0; i < libraries.size(); i++) urls[i] = libraries.get(i).toUri().toURL();
            try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
                Class<?> encoderClass = loader.loadClass("org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder");
                Object encoder = encoderClass.getConstructor(int.class).newInstance(10);
                String hash = (String) encoderClass.getMethod("encode", CharSequence.class).invoke(encoder, password);
                boolean matches = (boolean) encoderClass.getMethod("matches", CharSequence.class, String.class)
                        .invoke(encoder, password, hash);
                if (!matches) throw new IllegalStateException("BCrypt verification failed");
                return hash;
            }
        } finally {
            for (Path library : libraries) Files.deleteIfExists(library);
            Files.deleteIfExists(temporaryDirectory);
        }
    }
}
