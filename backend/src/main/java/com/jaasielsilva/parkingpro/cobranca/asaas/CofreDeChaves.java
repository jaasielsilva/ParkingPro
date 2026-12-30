package com.jaasielsilva.parkingpro.cobranca.asaas;

import com.jaasielsilva.parkingpro.shared.Hashing;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cifra (AES-256-GCM) das chaves de API do Asaas, com chave propria (ASAAS_ENCRYPTION_KEY), separada da do MFA. O texto
 * cifrado leva o identificador da chave usada: na troca, a anterior continua so para ler. O tenant entra como dado
 * autenticado, entao o valor copiado para a linha de outra conta nao abre.
 */
@Component
public class CofreDeChaves {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    /** Identificador -> chave; a primeira e a atual. */
    private final Map<String, SecretKeySpec> chaves = new LinkedHashMap<>();

    public CofreDeChaves(AsaasProperties props) {
        incluir(props.encryptionKey(), "ASAAS_ENCRYPTION_KEY");
        if (!chaves.isEmpty()) {
            incluir(props.encryptionKeyAnterior(), "ASAAS_ENCRYPTION_KEY_ANTERIOR");
        }
    }

    private void incluir(String base64, String variavel) {
        if (base64 == null || base64.isBlank()) {
            return;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(variavel + " deve estar em base64");
        }
        if (raw.length != 32) {
            throw new IllegalStateException(variavel + " deve ter 32 bytes (AES-256). Gere com: openssl rand -base64 32");
        }
        chaves.put(Hashing.sha256Hex(base64.trim()).substring(0, 8), new SecretKeySpec(raw, "AES"));
    }

    public boolean disponivel() {
        return !chaves.isEmpty();
    }

    public String cifrar(String valor, long tenantId) {
        Map.Entry<String, SecretKeySpec> atual = chaves.entrySet().iterator().next();
        try {
            byte[] iv = Hashing.randomBytes(IV_BYTES);
            byte[] ct = cifra(Cipher.ENCRYPT_MODE, atual.getValue(), iv, tenantId).doFinal(valor.getBytes(StandardCharsets.UTF_8));
            return atual.getKey() + ":" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao cifrar", e);
        }
    }

    public String decifrar(String cifrado, long tenantId) {
        String[] partes = cifrado.split(":", 2);
        SecretKeySpec chave = chaves.get(partes[0]);
        if (chave == null || partes.length != 2) {
            throw new IllegalStateException("Chave de cifra do Asaas ausente: confira ASAAS_ENCRYPTION_KEY");
        }
        try {
            byte[] in = Base64.getDecoder().decode(partes[1]);
            byte[] iv = java.util.Arrays.copyOf(in, IV_BYTES);
            return new String(cifra(Cipher.DECRYPT_MODE, chave, iv, tenantId).doFinal(in, IV_BYTES, in.length - IV_BYTES),
                    StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Falha ao decifrar a chave do Asaas", e);
        }
    }

    private static Cipher cifra(int modo, SecretKeySpec chave, byte[] iv, long tenantId) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(modo, chave, new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(("tenant=" + tenantId).getBytes(StandardCharsets.UTF_8));
        return c;
    }
}
