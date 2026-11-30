package com.minibank.ai.knowledge.documents;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.minibank.foundation.ApiProblem;

/** INSTREAM scans the exact upload bytes. No client-supplied scan verdict is accepted. */
@Component
public class ClamAvScanner implements ContentScanner {
    private final String host; private final int port;
    public ClamAvScanner(@Value("${KNOWLEDGE_SCAN_HOST:clamav}") String host, @Value("${KNOWLEDGE_SCAN_PORT:3310}") int port) {this.host=host;this.port=port;}
    public void requireClean(byte[] content) {
        try(var socket=new Socket()){
            socket.connect(new InetSocketAddress(host,port),3000);socket.setSoTimeout(15000);
            var output=new DataOutputStream(socket.getOutputStream());output.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for(int offset=0;offset<content.length;offset+=8192){int size=Math.min(8192,content.length-offset);output.writeInt(size);output.write(content,offset,size);}
            output.writeInt(0);output.flush();
            var response=new ByteArrayOutputStream();int value;
            while((value=socket.getInputStream().read())!=-1&&value!=0){if(response.size()>=1024)throw new IOException("Invalid scanner response");response.write(value);}
            String verdict=response.toString(StandardCharsets.US_ASCII);
            if(verdict.endsWith(" FOUND"))throw new ApiProblem(422,"MALWARE_DETECTED","Document rejected by malware scanner");
            if(!verdict.equals("stream: OK"))throw new IOException("Scan not clean");
        }catch(ApiProblem rejected){throw rejected;}
        catch(IOException failure){throw new ApiProblem(503,"SCANNER_UNAVAILABLE","A successful malware scan is required before ingestion");}
    }
}
