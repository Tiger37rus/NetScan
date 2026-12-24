package ru.treenota.netscan;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.util.Base64;
import java.io.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.UTF_8;

final class PppoeVault {
    private static final String ALIAS="netscan.pppoe.v1";
    static synchronized SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey key=(SecretKey)ks.getKey(ALIAS,null);
        if(key!=null)return key;
        if(!create)throw new IOException();
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return g.generateKey();
    }
    static String seal(SecretKey key,String name,String login,String password,String service)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(name.getBytes(UTF_8));
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(data);
        out.writeUTF(login);out.writeUTF(password);out.writeUTF(service);
        Base64.Encoder enc=Base64.getEncoder();
        return enc.encodeToString(c.getIV())+"."+enc.encodeToString(c.doFinal(data.toByteArray()));
    }
    static String[] open(SecretKey key,String name,String record)throws Exception{
        int split=record.indexOf('.');
        Base64.Decoder dec=Base64.getDecoder();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,dec.decode(record.substring(0,split))));
        c.updateAAD(name.getBytes(UTF_8));
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(c.doFinal(dec.decode(record.substring(split+1)))));
        return new String[]{in.readUTF(),in.readUTF(),in.readUTF()};
    }
}
