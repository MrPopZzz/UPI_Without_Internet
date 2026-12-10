package com.zeronetpay.upioffline.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.zeronetpay.upioffline.model.Transaction;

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
	
	
}
