package com.running.studio.security;

import com.running.studio.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Future provider credentials only; no public API accepts credentials in this batch. */
@Component
public class CredentialCipher {
    private final String configuredKey;
    private final String keyId;
    private final SecureRandom random=new SecureRandom();
    public CredentialCipher(@Value("${STUDIO_CREDENTIAL_KEY:}") String key,@Value("${STUDIO_CREDENTIAL_KEY_ID:local-v1}") String keyId) { configuredKey=key;this.keyId=keyId; }
    public String keyId(){return keyId;}
    public void requireConfigured(){key();}
    private byte[] key() {
        if(!keyId.matches("[A-Za-z0-9_-]{1,64}"))throw new ApiException(503,"凭证密钥标识配置无效");
        if(configuredKey.isBlank())throw new ApiException(503,"凭证存储密钥未配置");
        try {var key=Base64.getDecoder().decode(configuredKey);if(key.length!=32)throw new IllegalArgumentException();return key;}catch(IllegalArgumentException exception){throw new ApiException(503,"凭证存储密钥配置无效");}
    }
    private byte[] aad(Long userId,Long deviceId,String provider) { if(userId==null||userId<=0||deviceId==null||deviceId<=0||provider==null||!provider.matches("[A-Z0-9_]{1,32}"))throw new ApiException(400,"凭证上下文不合法");return (userId+":"+deviceId+":"+provider+":"+keyId).getBytes(StandardCharsets.UTF_8); }
    public String encrypt(String value,Long userId,Long deviceId,String provider) {
        var key=key();byte[] nonce=new byte[12];random.nextBytes(nonce);
        try {var cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(aad(userId,deviceId,provider));return "1."+keyId+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(nonce)+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception exception){throw new ApiException(503,"凭证加密失败");}
    }
    public String decrypt(String envelope,Long userId,Long deviceId,String provider) {
        var key=key();
        try {var parts=envelope.split("\\.");if(parts.length!=4||!parts[0].equals("1")||!parts[1].equals(keyId))throw new IllegalArgumentException();var nonce=Base64.getUrlDecoder().decode(parts[2]);if(nonce.length!=12)throw new IllegalArgumentException();var cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(aad(userId,deviceId,provider));return new String(cipher.doFinal(Base64.getUrlDecoder().decode(parts[3])),StandardCharsets.UTF_8);}catch(Exception exception){throw new ApiException(400,"凭证校验失败");}
    }
}
