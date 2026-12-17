package com.running.studio;
import static org.junit.jupiter.api.Assertions.*;
import com.running.studio.common.ApiException;
import com.running.studio.security.CredentialCipher;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;
class CredentialCipherUnitTest {
    private CredentialCipher cipher(){byte[] key=new byte[32];new SecureRandom().nextBytes(key);return new CredentialCipher(Base64.getEncoder().encodeToString(key),"test-key");}
    @Test void roundTripUsesFreshNonce(){var cipher=cipher();String a=cipher.encrypt("unit-fixture-only",1L,9L,"COROS");String b=cipher.encrypt("unit-fixture-only",1L,9L,"COROS");assertNotEquals(a,b);assertEquals("unit-fixture-only",cipher.decrypt(a,1L,9L,"COROS"));assertFalse(a.contains("unit-fixture-only"));}
    @Test void differentOwnerDeviceOrProviderCannotDecrypt(){var cipher=cipher();String value=cipher.encrypt("unit-fixture-only",1L,9L,"COROS");assertThrows(ApiException.class,()->cipher.decrypt(value,2L,9L,"COROS"));assertThrows(ApiException.class,()->cipher.decrypt(value,1L,10L,"COROS"));assertThrows(ApiException.class,()->cipher.decrypt(value,1L,9L,"GARMIN"));}
    @Test void missingKeyFailsClosed(){var cipher=new CredentialCipher("","test-key");assertEquals(503,assertThrows(ApiException.class,()->cipher.encrypt("fixture",1L,1L,"COROS")).getStatus());}
}
