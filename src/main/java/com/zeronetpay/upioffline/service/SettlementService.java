package com.zeronetpay.upioffline.service;

import java.math.BigDecimal;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.zeronetpay.upioffline.model.Account;
import com.zeronetpay.upioffline.model.AccountRepository;
import com.zeronetpay.upioffline.model.PaymentInstruction;
import com.zeronetpay.upioffline.model.Transaction;
import com.zeronetpay.upioffline.model.TransactionRepository;

/**
 * This is where the actual ledger update happens. Wrapped in a DB transaction 
 * so either BOTH the debit and credit happen, or neither does.
 * 
 * The @Version column on Account gives us optimistic locking i.e if two threads
 * somehow get past idempotency and both try to debit the same account, the second 
 * one will fail with OptimisticLockException rather than corrupting the balance.
 * (In a demo, the idempotency layer should always catch this first, but defence in depth.)  
 */
@Service
public class SettlementService {

	private static final Logger log = LoggerFactory.getLogger(SettlementService.class);
	
	@Autowired
	private final AccountRepository accountRepository;
	
	@Autowired
	private final TransactionRepository transactionRepository;
	
	@Transactional
	public Transaction settle(PaymentInstruction instruction, String packetHash,
			String bridgeNodeId, int hopCount) 
	{
		Account sender = accountRepository.findById(instruction.getSenderVpa())
				.orElseThrow(() -> new IllegalArgumentException(
						"Unknown Sender VPA: " + instruction.getSenderVpa()));
		
		Account receiver = accountRepository.findById(instruction.getReceiverVpa())
				.orElseThrow(() -> new IllegalArgumentException(
						"Unknown Receiver VPA: " + instruction.getReceiverVpa()));
		
		BigDecimal amount = instruction.getAmount();
		if(amount.signum() <= 0) {
			throw new IllegalArgumentException("Amount must be positive");
		}
		
		if(sender.getBalance().compareTo(amount) < 0) {
			log.warn("Insufficient balance: {} has Rs.{}, tried to send Rs.{}",
					sender.getVpa(), sender.getBalance(), amount);
			
			return recordRejected(instruction, packetHash, bridgeNodeId, hopCount);
		}
		
		sender.setBalance(sender.getBalance().subtract(amount));
		receiver.setBalance(receiver.getBalance().add(amount));
		accountRepository.save(sender);
		accountRepository.save(receiver);
		
		Transaction tx = new Transaction();
		tx.setPacketHash(packetHash);
		tx.setSenderVpa(instruction.getSenderVpa());
		tx.setReceiverVpa(instruction.getReceiverVpa());
		tx.setAmount(amount);
		tx.setSignedAt(Instant.ofEpochMilli(instruction.getSignedAt()));
		tx.setSettledAt(Instant.now());
		tx.setBridgeNodeId(bridgeNodeId);
		tx.setHopCount(hopCount);
		tx.setStatus(Transaction.Status.SETTLED);
		transactionRepository.save(tx);
		
		log.info("SETTLED Rs.{} from {} to {} (packetHash={}, bridge={}, hop={})",
				amount, sender.getVpa(), receiver.getVpa(),
				packetHash.substring(0, 12) + "...", bridgeNodeId, hopCount);
		
		return tx;
	}
	
	public Transaction recordRejected(PaymentInstruction instruction, String packetHash,
			String bridgeNodeId, int hopCount)
	{
		Transaction tx = new Transaction();
		tx.setPacketHash(packetHash);
		tx.setSenderVpa(instruction.getSenderVpa());
		tx.setReceiverVpa(instruction.getReceiverVpa());
		tx.setAmount(instruction.getAmount());
		tx.setSignedAt(Instant.ofEpochMilli(instruction.getSignedAt()));
		tx.setSettledAt(Instant.now());
		tx.setBridgeNodeId(bridgeNodeId);
		tx.setHopCount(hopCount);
		tx.setStatus(Transaction.Status.REJECTED);
		
		return transactionRepository.save(tx);
	}
}
