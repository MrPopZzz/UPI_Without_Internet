package com.zeronetpay.upioffline.service;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.zeronetpay.upioffline.crypto.HybridCryptoService;
import com.zeronetpay.upioffline.model.MeshPacket;
import com.zeronetpay.upioffline.model.PaymentInstruction;
import com.zeronetpay.upioffline.model.Transaction;

/**
 * Manages the full server-side pipeline for one inbound packet from a
 * bridge node:
 * 
 * 		- Hash the ciphertext.
 * 		- Try to claim the hash via the idempotency cache.
 * 			- If already claimed then this is duplicate. Drop it.
 * 		- Decrypt the ciphertext with the server's private key.
 * 			- If decryption fails: tampered or junk. Reject it.
 * 		- Check freshness - reject if signedAt is too old (replay protection).
 * 		- Hand off to SettlementService for the actual debit/credit part.
 */
@Service
public class BridgeIngestionService {

	private static final Logger log = LoggerFactory.getLogger(BridgeIngestionService.class);
	
	@Autowired
	private final IdempotencyService idempotencyService;
	
	@Autowired
	private final SettlementService settlementService;
	
	@Autowired
	private final HybridCryptoService crypto;
	
	@Value("${upi.mesh.packet-max-age-seconds:86400}")
	private long maxAgeSeconds;
	
	public record IngestResult(String outcome, String packetHash, String reason, Long transactionId) {
		public static IngestResult settled(String hash, Transaction tx) {
			return new IngestResult("SETTLED", hash, null, tx.getId());
		}
		
		public static IngestResult duplicate(String hash) {
			return new IngestResult("DUPLICATE_DROPPED", hash, null, null);
		}
		
		public static IngestResult invalid(String hash, String reason) {
			return new IngestResult("INVALID", hash, reason, null);
		}
	}
	
	// ----------- Ingestion ------------
	public IngestResult ingest(MeshPacket packet, String bridgeNodeId, int hopCount) {
		try {
			String packetHash = crypto.hashCiphertext(packet.getCiphertext());
			
			// ------ Idempotency gate -------
			if(!idempotencyService.claim(packetHash)) {
				log.info("DUPLICATE packet {} from bridge {} - dropped",
						packetHash.substring(0, 12) + "...", bridgeNodeId);
				
				return IngestResult.duplicate(packetHash);
			}
			
			// ------- Decrypt --------
			PaymentInstruction paymentInstruction;
			try {
				paymentInstruction = crypto.decrypt(packet.getCiphertext());
			} catch (Exception e) {
				log.warn("Decryption failed for packet {}: {}",
						packetHash.substring(0, 12) + "...", e.getMessage());
				
				return IngestResult.invalid(packetHash, "decryption_failed");
			}
			
			// -------- Freshness check (replay protection) ----------
			long ageSeconds = (Instant.now().toEpochMilli() - paymentInstruction.getSignedAt()) / 1000;
			if(ageSeconds > maxAgeSeconds) {
				log.warn("Packet {} too old ({}s), rejected",
						packetHash.substring(0, 12) + "...", ageSeconds);
				
				return IngestResult.invalid(packetHash, "stale_packet");
			}
			
			// small clock-skew tolerance
			if(ageSeconds < -300) {
				return IngestResult.invalid(packetHash, "future_dated");
			}
			
			// ----- Settle -----
			Transaction tx = settlementService.settle(paymentInstruction, packetHash, bridgeNodeId, hopCount);
			return IngestResult.settled(packetHash, tx);
			
		} catch (Exception e) {
			log.error("Ingestion error: {}", e.getMessage(), e);
			return IngestResult.invalid("?", "internal_error: " + e.getMessage());
		}
	}
}
