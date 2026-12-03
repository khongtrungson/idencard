package com.idencard.test;

import com.licel.jcardsim.io.JavaxSmartCardInterface;
import javacard.framework.AID;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Simple Socket Server for jCardSim
 * Allows Android app to connect via SocketCardTransceiver
 */
public class JCardSimServer {
    
    private static final int PORT = 9025;
    private static final byte[] APPLET_AID = {
        (byte)0xF0, 0x00, 0x00, 0x00, 0x01, 0x01, 0x02, 0x03, 0x04
    };
    
    public static void main(String[] args) throws Exception {
        System.out.println("Starting jCardSim Socket Server on port " + PORT + "...");
        
        // Create simulator instance
        JavaxSmartCardInterface simulator = new JavaxSmartCardInterface();
        
        // Load and install applet
        AID aid = new AID(APPLET_AID, (short)0, (byte)APPLET_AID.length);
        byte[] installData = new byte[0];
        
        simulator.installApplet(aid, com.idencard.applet.IdenCardApplet.class, installData, (short)0, (byte)installData.length);
        simulator.selectApplet(aid);
        
        System.out.println("Applet installed and selected: " + bytesToHex(APPLET_AID));
        System.out.println("Waiting for connections...");
        
        // Start server socket
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket clientSocket = serverSocket.accept();
                System.out.println("Client connected: " + clientSocket.getInetAddress());
                
                new Thread(() -> handleClient(simulator, clientSocket)).start();
            }
        }
    }
    
    private static void handleClient(JavaxSmartCardInterface simulator, Socket socket) {
        try (
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream())
        ) {
            while (!socket.isClosed()) {
                // Read APDU length (2 bytes)
                int length = in.readUnsignedShort();
                
                // Read APDU command
                byte[] command = new byte[length];
                in.readFully(command);
                
                System.out.println("-> C-APDU: " + bytesToHex(command));
                
                // Process command
                byte[] response = simulator.transmitCommand(command);
                
                System.out.println("<- R-APDU: " + bytesToHex(response));
                
                // Send response length + data
                out.writeShort(response.length);
                out.write(response);
                out.flush();
            }
        } catch (Exception e) {
            System.out.println("Client disconnected: " + e.getMessage());
        }
    }
    
    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X ", b));
        }
        return sb.toString().trim();
    }
}
