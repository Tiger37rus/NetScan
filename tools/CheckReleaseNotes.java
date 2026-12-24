import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipFile;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CheckReleaseNotes {
    private static final String ENTRY = "assets/CHANGELOG_USER.txt";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected APK and notes paths");
        try (ZipFile apk = new ZipFile(args[0])) {
            if (apk.stream().filter(e -> ENTRY.equals(e.getName())).count() != 1)
                throw new IllegalStateException("Expected one " + ENTRY);
            byte[] data;
            try (var stream = apk.getInputStream(apk.getEntry(ENTRY))) {
                data = stream.readNBytes(8193);
            }
            if (data.length > 8192 || !Arrays.equals(data, Files.readAllBytes(Path.of(args[1]))))
                throw new IllegalStateException("APK notes differ from the source or exceed 8192 bytes");
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data))
                    .toString().replaceFirst("^\\uFEFF", "").strip();
            if (text.isEmpty() || text.length() > 500 ||
                    text.chars().anyMatch(c -> c < 32 && c != '\n' && c != '\r' && c != '\t'))
                throw new IllegalStateException("Expected 1 to 500 characters in " + ENTRY);
            System.out.println("NETSCAN_RELEASE_NOTES_OK");
        }
    }
}
