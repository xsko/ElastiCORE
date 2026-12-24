package behavior;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.encrypt.TextEncryptor;

/**
 * The application's own ciphers, as a company's encryption product would be called: beans of Spring's TextEncryptor, one
 * for each policy the model names and one for the columns without. What they write says which one it was.
 */
@Configuration
class Ciphers {

    @Bean
    @Primary
    TextEncryptor companyCipher() {
        return cipher("companyCipher");
    }

    @Bean
    TextEncryptor nameCipher() {
        return cipher("nameCipher");
    }

    @Bean("phone-cipher")
    TextEncryptor phoneCipher() {
        return cipher("phone-cipher");
    }

    private static TextEncryptor cipher(String name) {
        return new TextEncryptor() {
            @Override
            public String encrypt(String text) {
                return name + ":" + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
            }

            @Override
            public String decrypt(String encryptedText) {
                if (!encryptedText.startsWith(name + ":")) throw new IllegalArgumentException(name + " did not write " + encryptedText);
                return new String(Base64.getDecoder().decode(encryptedText.substring(name.length() + 1)), StandardCharsets.UTF_8);
            }
        };
    }
}
