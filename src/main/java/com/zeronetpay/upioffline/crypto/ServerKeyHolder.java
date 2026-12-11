package com.zeronetpay.upioffline.crypto;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * This holds the server's RSA keypair.
 * 
 * In production, the private key would live in an HSM (Hardware Security Module)
 * or atleast a KMS like AWS KMS / HashiCorp Vault. NEVER in the JAR or source.
 * 
 * For this demonstration, we generate a fresh keypair on every startup. The public
 * key is exposed via /api/server-key so the simulated sender devices can use
 * it to encrypt payloads.
 */
@Component
public class ServerKeyHolder {

	private static final Logger log = LoggerFactory.getLogger(ServerKeyHolder.class);
	
	public KeyPair keyPair;
	
	@PostConstruct
	public void init() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		this.keyPair = generator.generateKeyPair();
		log.info("Server RSA keypair generated (2048-bit). Public key fingerprint: {}",
				getPublicKeyBase64().substring(0, 32) + "...");
	}
	
	public PublicKey getPublicKey() {
		return keyPair.getPublic();
	}
	
	public PrivateKey getPrivateKey() {
		return keyPair.getPrivate();
	}
	
	public String getPublicKeyBase64() {
		return Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
	}
}
