// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.CRC32;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Optional, local CubeBridge-to-CubeBridge observation. Not a cube protocol.
 * The pairing code is transferred off-air, once. Its last two letters only
 * catch transcription errors. Neither the key nor an Android device address
 * is used as the pairing code. A fresh challenge belongs to one open window.
 */
final class BuddyProof {
    private static final String ALPHABET="23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final SecureRandom RNG=new SecureRandom();
    static final int NONCE=10;
    private static final byte[] DOMAIN="CubeBridge/observer/v1".getBytes(StandardCharsets.US_ASCII);
    private final byte[] secret;
    private static String check(String raw){
        CRC32 crc=new CRC32();
        crc.update(raw.getBytes(StandardCharsets.US_ASCII));
        int pair=(int)crc.getValue();
        return ""+ALPHABET.charAt((pair>>>5)&31)+ALPHABET.charAt(pair&31);
    }
    static String generate(){
        StringBuilder s=new StringBuilder(28);
        for(int i=0;i<26;i++)s.append(ALPHABET.charAt(RNG.nextInt(32)));
        return s.toString()+check(s.toString());
    }
    static String normalize(String input){
        if(input==null || input.length()>96)return "";
        String code=input.replace("-","").replaceAll("\\s","").toUpperCase(Locale.ROOT);
        if(code.length()!=28)return "";
        for(int i=0;i<code.length();i++)if(ALPHABET.indexOf(code.charAt(i))<0)return "";
        return check(code.substring(0,26)).equals(code.substring(26))?code:"";
    }
    static String display(String key){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<key.length();i+=4){
            if(i>0)out.append(i==16?'\n':' ');
            out.append(key,i,i+4);
        }
        return out.toString();
    }
    BuddyProof(String key){
        String code=normalize(key);
        if(code.isEmpty())throw new IllegalArgumentException("setup code");
        secret=code.substring(0,26).getBytes(StandardCharsets.US_ASCII);
    }
    static byte[] challenge(){byte[] value=new byte[NONCE];RNG.nextBytes(value);return value;}
    static boolean tagged(UUID uuid){return uuid!=null && uuid.getMostSignificantBits()>>>48==0xcb22L;}
    // One legacy service-data AD structure. The UUID is a namespace plus
    // 112 bits of HMAC-SHA-256. 2 + 16 + 10 (+ up to 3 flags) fits 31 bytes.
    // Requests and responses are separate from the connectable GAN packets.
    UUID sign(String name,byte[] id,byte[] nonce,byte[] address){
        if(name==null || name.length()>24 || !BroadcastLease.valid(id) ||
                nonce==null || nonce.length!=NONCE || (address!=null && !BroadcastLease.valid(address)))
            throw new IllegalArgumentException("observation");
        try{
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret,"HmacSHA256"));
            mac.update(DOMAIN);
            mac.update((byte)(address==null?1:2));
            mac.update(name.getBytes(StandardCharsets.US_ASCII));
            mac.update(id);
            mac.update(nonce);
            if(address!=null)mac.update(address);
            byte[] bytes=mac.doFinal();
            bytes[0]=(byte)0xcb;bytes[1]=0x22;
            ByteBuffer b=ByteBuffer.wrap(bytes);
            return new UUID(b.getLong(),b.getLong());
        }catch(GeneralSecurityException unavailable){throw new IllegalStateException("observer not available");}
    }
    boolean matches(UUID tag,String name,byte[] id,byte[] nonce,byte[] address){
        if(!tagged(tag) || nonce==null || nonce.length!=NONCE || !BroadcastLease.valid(id) ||
                name==null || name.length()>24 || (address!=null && !BroadcastLease.valid(address)))return false;
        return MessageDigest.isEqual(bytes(sign(name,id,nonce,address)),bytes(tag));
    }
    private static byte[] bytes(UUID value){
        return ByteBuffer.allocate(16).putLong(value.getMostSignificantBits()).putLong(value.getLeastSignificantBits()).array();
    }
    void destroy(){Arrays.fill(secret,(byte)0);}
}
