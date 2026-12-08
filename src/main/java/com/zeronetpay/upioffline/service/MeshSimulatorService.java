package com.zeronetpay.upioffline.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MeshSimulatorService {

	private static final Logger log = LoggerFactory.getLogger(MeshSimulatorService.class);
	private final Map<String, VirtualDevice> devices = new ConcurrentHashMap<>();
	
	
}
