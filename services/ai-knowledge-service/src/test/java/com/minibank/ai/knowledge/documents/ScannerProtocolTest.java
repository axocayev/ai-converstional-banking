package com.minibank.ai.knowledge.documents;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import com.minibank.foundation.ApiProblem;
import static org.junit.jupiter.api.Assertions.*;

class ScannerProtocolTest {
    void verdict(String response,Integer expected)throws Exception{
        try(var server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());var executor=Executors.newSingleThreadExecutor()){
            var received=executor.submit(()->{try(var socket=server.accept()){
                var in=new DataInputStream(socket.getInputStream());assertEquals("zINSTREAM\0",new String(in.readNBytes(10)));var bytes=new ByteArrayOutputStream();int size;while((size=in.readInt())!=0)bytes.write(in.readNBytes(size));
                socket.getOutputStream().write((response+"\0").getBytes());return bytes.toByteArray();
            }});
            var scanner=new ClamAvScanner("127.0.0.1",server.getLocalPort());byte[] input="synthetic scan content".getBytes();
            if(expected==null)scanner.requireClean(input);else assertEquals(expected.intValue(),assertThrows(ApiProblem.class,()->scanner.requireClean(input)).status());
            assertArrayEquals(input,received.get(5,TimeUnit.SECONDS));
        }
    }
    @Test void cleanVerdictScansExactUploadBytes()throws Exception{verdict("stream: OK",null);}
    @Test void infectedVerdictRejectsWithoutLeakingSignature()throws Exception{verdict("stream: synthetic FOUND",422);}
    @Test void errorsAndTruncatedVerdictsFailClosed()throws Exception{verdict("stream: ERROR",503);verdict("",503);}
}
