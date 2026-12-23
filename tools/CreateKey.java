import java.nio.file.*;
import java.security.*;
import java.util.*;

class CreateKey {
    public static void main(String[] args) throws Exception {
        Path home=Path.of(System.getProperty("user.home"));
        Path old=home.resolve(".netscan-signing");
        Path dir=home.resolve("Desktop/Project/NetScan/Keys");
        if(!Files.notExists(old,LinkOption.NOFOLLOW_LINKS))
            throw new IllegalStateException("Check existing signing files in "+old+" and copy them to "+dir+" instead of generating another key.");
        Files.createDirectories(dir.getParent());
        if(Files.exists(dir)) throw new IllegalStateException("Already exists. No key replaced: "+dir);
        Files.createDirectory(dir);
        if(dir.getFileSystem().supportedFileAttributeViews().contains("posix"))
            Files.setPosixFilePermissions(dir,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        byte[] random=new byte[32];
        new SecureRandom().nextBytes(random);
        String password=HexFormat.of().formatHex(random);
        Path key=dir.resolve("netscan.p12");
        Files.writeString(dir.resolve("signing.properties"),"password="+password+"\n",StandardOpenOption.CREATE_NEW);
        var proc=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",java.io.File.separatorChar==92?"keytool.exe":"keytool").toString(),
            "-genkeypair","-alias","netscan","-keyalg","RSA","-keysize","3072","-validity","15000",
            "-dname","CN=NetScan Android Release","-storetype","PKCS12","-keystore",key.toString(),
            "-storepass:env","NS_KEY_PASS","-noprompt");
        proc.environment().put("NS_KEY_PASS",password);
        if(proc.inheritIO().start().waitFor()!=0) throw new IllegalStateException("keytool failed. Inspect "+dir);
        KeyStore store=KeyStore.getInstance(key.toFile(),password.toCharArray());
        if(!store.isKeyEntry("netscan")) throw new IllegalStateException("Missing alias");
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(store.getCertificate("netscan").getEncoded()));
        Files.writeString(dir.resolve("certificate.sha256"),digest+"\n",StandardOpenOption.CREATE_NEW);
        System.out.println("Back up this private directory securely: "+dir);
        System.out.println("Public certificate SHA-256: "+digest);
    }
}
