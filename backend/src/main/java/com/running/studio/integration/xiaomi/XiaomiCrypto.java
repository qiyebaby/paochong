package com.running.studio.integration.xiaomi;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

/**
 * 小米运动健康云协议的签名/加密原语（非官方，参考开源 mifit 的协议说明实现）。
 * signedNonce = b64(SHA256(b64decode(ssecurity)+b64decode(nonce)))；
 * RC4 以 signedNonce 为钥并丢弃前 1024 字节；签名 = b64(SHA1(METHOD&path&排序k=v&signedNonce))。
 */
final class XiaomiCrypto {
    private XiaomiCrypto() {}
    private static final SecureRandom RANDOM = new SecureRandom();

    static String b64(byte[] v) { return Base64.getEncoder().encodeToString(v); }
    static byte[] unb64(String v) { return Base64.getDecoder().decode(v); }

    static String generateNonce() {
        byte[] payload = new byte[12];
        byte[] rand = new byte[8];
        RANDOM.nextBytes(rand);
        System.arraycopy(rand, 0, payload, 0, 8);
        int minutes = (int) (System.currentTimeMillis() / 60000L);
        payload[8] = (byte) (minutes >>> 24);
        payload[9] = (byte) (minutes >>> 16);
        payload[10] = (byte) (minutes >>> 8);
        payload[11] = (byte) minutes;
        return b64(payload);
    }

    static String signedNonce(String ssecurity, String nonce) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(unb64(ssecurity));
            digest.update(unb64(nonce));
            return b64(digest.digest());
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    static String signature(String method, String path, Map<String, String> params, String signedNonce) {
        var sb = new StringBuilder(method.toUpperCase()).append('&').append(path);
        new TreeMap<>(params).forEach((k, v) -> sb.append('&').append(k).append('=').append(v));
        sb.append('&').append(signedNonce);
        try {
            return b64(MessageDigest.getInstance("SHA-1").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** RC4，构造时丢弃前 1024 字节密钥流，状态在一次调用内连续。 */
    static final class Rc4 {
        private final int[] state = new int[256];
        private int i, j;
        Rc4(byte[] key) {
            for (int n = 0; n < 256; n++) state[n] = n;
            int jj = 0;
            for (int n = 0; n < 256; n++) {
                jj = (jj + state[n] + (key[n % key.length] & 0xFF)) & 0xFF;
                int t = state[n]; state[n] = state[jj]; state[jj] = t;
            }
            apply(new byte[1024]);
        }
        byte[] apply(byte[] data) {
            byte[] out = new byte[data.length];
            for (int n = 0; n < data.length; n++) {
                i = (i + 1) & 0xFF;
                j = (j + state[i]) & 0xFF;
                int t = state[i]; state[i] = state[j]; state[j] = t;
                out[n] = (byte) (data[n] ^ state[(state[i] + state[j]) & 0xFF]);
            }
            return out;
        }
    }

    /** 签名并加密请求参数：加 rc4_hash__ 后按 key 排序用同一 RC4 流逐个加密，再附 signature 与 _nonce。 */
    static Map<String, String> encryptParams(String method, String path, Map<String, String> params, String nonce, String ssecurity) {
        String sn = signedNonce(ssecurity, nonce);
        var plain = new TreeMap<String, String>();
        params.forEach((k, v) -> { if (!k.isEmpty() && v != null && !v.isEmpty()) plain.put(k, v); });
        plain.put("rc4_hash__", signature(method, path, plain, sn));
        var cipher = new Rc4(unb64(sn));
        var encrypted = new TreeMap<String, String>();
        plain.forEach((k, v) -> encrypted.put(k, b64(cipher.apply(v.getBytes(StandardCharsets.UTF_8)))));
        encrypted.put("signature", signature(method, path, encrypted, sn));
        encrypted.put("_nonce", nonce);
        return encrypted;
    }

    static String decryptBody(String body, String nonce, String ssecurity) {
        byte[] key = unb64(signedNonce(ssecurity, nonce));
        return new String(new Rc4(key).apply(unb64(body.trim())), StandardCharsets.UTF_8);
    }

    /** STS clientSign = b64(SHA1("nonce=<nonce>&<ssecurity>"))。 */
    static String clientSign(String nonce, String ssecurity) {
        try {
            return b64(MessageDigest.getInstance("SHA-1")
                .digest(("nonce=" + nonce + "&" + ssecurity).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
