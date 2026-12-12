package com.zeronetpay.upioffline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.zeronetpay.upioffline.crypto.HybridCryptoService;
import com.zeronetpay.upioffline.crypto.ServerKeyHolder;
import com.zeronetpay.upioffline.model.AccountRepository;
import com.zeronetpay.upioffline.model.MeshPacket;
import com.zeronetpay.upioffline.model.PaymentInstruction;
import com.zeronetpay.upioffline.service.BridgeIngestionService;
import com.zeronetpay.upioffline.service.IdempotencyService;
import com.zeronetpay.upioffline.service.ProductionService;

/**
 * The Idempotency test. 
 * 
 * It simulates the "three bridges deliver at the same instant" scenario
 * the user explicitly cared about.
 */
@SpringBootTest
public class IdempotencyConcurrencyTest {

	@Autowired
	private ProductionService productionService;
	
	@Autowired
	private BridgeIngestionService bridgeIngestionService;
	
	@Autowired
	private IdempotencyService idempotencyService;
	
	@Autowired
	private AccountRepository accountRepository;
	
	@Autowired
	private HybridCryptoService hybridCryptoService;
	
	@Autowired
	private ServerKeyHolder serverKeyHolder;
	
	@BeforeEach
	void clear() {
		idempotencyService.clear();
	}
	
	@Test
	void singlePacketDeliveredByThreeBridgesSettlesExactlyOnce() throws Exception {
		// Capture starting balances
		BigDecimal sayanBefore = accountRepository.findById("sayan@demo")
				.orElseThrow().getBalance();
		BigDecimal arunBefore = accountRepository.findById("arun@demo")
				.orElseThrow().getBalance();
		
		// 1 packet, but we'll deliver it from 3 "bridges" simultaneously
		MeshPacket packet = productionService.createPacket("sayan@demo", "arun@demo",
				new BigDecimal("100.00"), "1234", 5);
		
		ExecutorService pool = Executors.newFixedThreadPool(3);
		CountDownLatch start = new CountDownLatch(1);
		AtomicInteger settled = new AtomicInteger();
		AtomicInteger duplicates = new AtomicInteger();
		
		Future<?>[] futures = new Future[3];
		for(int i = 0; i<3; i++) {
			final String node = "bridge-" + i;
			futures[i] = pool.submit(() -> {
				try {
					start.await();
					BridgeIngestionService.IngestResult r = bridgeIngestionService
							.ingest(packet, node, 3);
					
					if("SETTLED".equals(r.outcome())) {
						settled.incrementAndGet();
					} else if("DUPLICATE_DROPPED".equals(r.outcome())) {
						duplicates.incrementAndGet();
					}
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			});
		}
		
		start.countDown();   // release all 3 threads at once
		for(Future<?> f : futures) {
			f.get(5, TimeUnit.SECONDS);
		}
		pool.shutdown();
		
		assertEquals(1, settled.get(), "exactly one bridge should settle");
		assertEquals(2, duplicates.get(), "the other two should be duplicates");
		
		// Balance moved exactly once
		BigDecimal sayanAfter = accountRepository.findById("sayan@demo")
				.orElseThrow().getBalance();
		BigDecimal arunAfter = accountRepository.findById("arun@demo")
				.orElseThrow().getBalance();
		assertEquals(sayanBefore.subtract(new BigDecimal("100.00")), sayanAfter);
		assertEquals(arunBefore.subtract(new BigDecimal("100.00")), arunAfter);
	}
	
	@Test
	void tamperedCiphertextIsRejected() throws Exception {
		MeshPacket packet = productionService.createPacket("sayan@demo", "arun@demo",
				new BigDecimal("50.00"), "1234", 5);
		
		// Flip a byte in the middle of the ciphertext
		char[] chars = packet.getCiphertext().toCharArray();
		chars[chars.length / 2] = chars[chars.length / 2] == 'A' ? 'B' : 'A';
		packet.setCiphertext(new String(chars));
		
		BridgeIngestionService.IngestResult r = bridgeIngestionService
				.ingest(packet, "bridge-x", 1);
		assertEquals("INVALID", r.outcome());
	}
	
	@Test
	void encryptDecryptRoundTrip() throws Exception {
		PaymentInstruction original = new PaymentInstruction(
				"sayan@demo", "arun@demo", new BigDecimal("123.45"),
				"abcdef", "nonce-1", System.currentTimeMillis());
		
		String ct = hybridCryptoService.encrypt(original, serverKeyHolder.getPublicKey());
		PaymentInstruction decrypted = hybridCryptoService.decrypt(ct);
		
		assertEquals(original.getSenderVpa(), decrypted.getSenderVpa());
		assertEquals(original.getReceiverVpa(), decrypted.getReceiverVpa());
		assertEquals(0, original.getAmount().compareTo(decrypted.getAmount()));
		assertEquals(original.getNonce(), decrypted.getNonce());
	}
}
