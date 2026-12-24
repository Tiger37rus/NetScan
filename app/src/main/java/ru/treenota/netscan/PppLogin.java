package ru.treenota.netscan;

import java.util.Arrays;
import java.security.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class PppLogin {
    final byte[] user,password;
    final boolean papAllowed;
    PppLogin(String login,String secret,boolean pap){
        user=login.getBytes(UTF_8);password=secret.getBytes(UTF_8);papAllowed=pap;
        if(user.length==0 || user.length>255 || password.length==0 || password.length>255){
            clear();throw new IllegalArgumentException();
        }
    }
    void clear(){Arrays.fill(password,(byte)0);Arrays.fill(user,(byte)0);}
    byte[] pap(){
        if(!papAllowed)throw new IllegalStateException();
        byte[] b=new byte[2+user.length+password.length];
        b[0]=(byte)user.length;System.arraycopy(user,0,b,1,user.length);
        b[1+user.length]=(byte)password.length;
        System.arraycopy(password,0,b,user.length+2,password.length);
        return b;
    }
    byte[] chap(int id,byte[] challenge){
        try{
            MessageDigest md=MessageDigest.getInstance("MD5");
            md.update((byte)id);md.update(password);
            byte[] b=new byte[17+user.length];b[0]=16;
            System.arraycopy(md.digest(challenge),0,b,1,16);
            System.arraycopy(user,0,b,17,user.length);
            return b;
        }catch(NoSuchAlgorithmException e){throw new IllegalStateException();}
    }
}
