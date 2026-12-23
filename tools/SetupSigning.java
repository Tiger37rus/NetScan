import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.swing.*;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

class SetupSigning {
    static void connect(Path home, char[] password) throws Exception {
        Path dir=home.resolve("Desktop/Project/NetScan/Keys");
        Path file=dir.resolve("netscan.jks");
        Path settings=home.resolve(".gradle/netscan-signing.properties");
        Path publicPin=dir.resolve("certificate.sha256");
        KeyStore ks=KeyStore.getInstance(file.toFile(),password);
        if (!(ks.getKey("netscan",password) instanceof PrivateKey))
            throw new KeyStoreException("Expected private key alias netscan");
        String pin=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(ks.getCertificate("netscan").getEncoded()));
        if (Files.exists(publicPin)) {
            if (!Files.readString(publicPin).trim().equalsIgnoreCase(pin))
                throw new KeyStoreException("Certificate mismatch. Check backup.");
        } else Files.writeString(publicPin,pin+"\n",CREATE_NEW);
        Properties p=new Properties();
        p.setProperty("password",new String(password));
        p.setProperty("type",ks.getType());
        p.setProperty("certificate",pin);
        Files.createDirectories(settings.getParent());
        if (Files.exists(settings)) {
            Properties previous=new Properties();
            try(var in=Files.newInputStream(settings)){ previous.load(in); }
            if (!previous.equals(p)) throw new KeyStoreException("Existing settings differ. No overwrite.");
        } else {
            if (Files.getFileStore(settings.getParent()).supportsFileAttributeView("posix"))
                Files.createFile(settings,java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            else Files.createFile(settings);
            try(var out=Files.newOutputStream(settings,StandardOpenOption.WRITE)){ p.store(out,"Private NetScan release settings"); }
        }
        System.out.println("NetScan signing ready. Certificate SHA-256: "+pin);
    }
    public static void main(String[] args) throws Exception {
        Path home=Path.of(System.getProperty("user.home"));
        if (!Files.isRegularFile(home.resolve("Desktop/Project/NetScan/Keys/netscan.jks")))
            throw new java.io.FileNotFoundException("Keys/netscan.jks");
        JPasswordField field=new JPasswordField(28);
        int answer=JOptionPane.showConfirmDialog(null,new Object[]{
            "NetScan / netscan.jks / alias netscan",
            "Enter the shared keystore and key password.",
            "Save as plain text in your private user profile:",
            home.resolve(".gradle/netscan-signing.properties").toString(),field},
            "NetScan signing",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
        if(answer!=JOptionPane.OK_OPTION) throw new IllegalStateException("Cancelled");
        char[] password=field.getPassword();
        field.setText("");
        try { connect(home,password); } finally { Arrays.fill(password,'\0'); }
    }
}
