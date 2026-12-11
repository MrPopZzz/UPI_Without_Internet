package com.zeronetpay.upioffline.service;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.zeronetpay.upioffline.crypto.HybridCryptoService;
import com.zeronetpay.upioffline.crypto.ServerKeyHolder;
import com.zeronetpay.upioffline.model.Account;
import com.zeronetpay.upioffline.model.AccountRepository;
import com.zeronetpay.upioffline.model.MeshPacket;
import com.zeronetpay.upioffline.model.PaymentInstruction;

/**
 * Helper service that:
 * 		- seeds demo accounts on startup
 * 		- simulates "sender phone creates an encrypted packet" flow 
 */
@Service
public class ProductionService {

	private static final Logger log = LoggerFactory.getLogger(ProductionService.class);
	
	@Autowired
	private AccountRepository accountRepository;
	
	@Autowired
	private HybridCryptoService crypto;
	
	@Autowired
	private ServerKeyHolder serverKey;
	
	public void seedAccounts() {
		if(accountRepository.count() == 0) {
			accountRepository.save(new Account("sayan@demo", "Sayan", new BigDecimal("5000.00")));
			accountRepository.save(new Account("aru@demo", "Aru", new BigDecimal("2000.00")));
			accountRepository.save(new Account("pooja@demo", "Pooja", new BigDecimal("1000.00")));
			accountRepository.save(new Account("shiuli@demo", "Shiuli", new BigDecimal("3000.00")));
			
			log.info("Seeded 4 demo accounts");
		}
	}
	
	/**
	 * Simulates the sender's phone
	 *   - build a PaymentInstruction with a fresh nonce + signedAt timestamp
	 *   - encrypt with the server's public key (hybrid RSA + AES)
	 *   - wrap in a mesh packet with ttl
	 *     
	 * In a real Android app, this exact code (minus the server side reference) would
	 * run on the phone. The phone would have already cached the server's public key
	 * during a previous online session.
	 * 
	 * @param senderVpa
	 * @param receiverVpa
	 * @param amount
	 * @param pin
	 * @param ttl
	 * @return
	 * @throws Exception
	 */
	public MeshPacket createPacket(String senderVpa, String receiverVpa, BigDecimal amount,
			String pin, int ttl) throws Exception
	{
		PaymentInstruction instruction = new PaymentInstruction(
				senderVpa,
				receiverVpa,
				amount,
				sha256hex(pin),
				UUID.randomUUID().toString(),  // nonce - gurantees uniqueness
				Instant.now().toEpochMilli()  // signedAt - for freshness check
		);
		
		String ciphertext = crypto.encrypt(instruction, serverKey.getPublicKey());
		
		MeshPacket packet = new MeshPacket();
		packet.setPacketId(UUID.randomUUID().toString());
		packet.setTtl(ttl);
		packet.setCreatedAt(Instant.now().toEpochMilli());
		packet.setCiphertext(ciphertext);
		
		return packet;
	}
	
	public String sha256hex(String input) throws Exception {
		MessageDigest md = MessageDigest.getInstance("SHA-256");
		byte[] hash = md.digest(input.getBytes());
		StringBuilder hex = new StringBuilder();
		
		for(byte b : hash) {
			hex.append(String.format("%02x", b));
		}
		
		return hex.toString();
	}
}
