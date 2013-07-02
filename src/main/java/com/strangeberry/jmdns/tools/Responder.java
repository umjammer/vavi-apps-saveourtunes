
package com.strangeberry.jmdns.tools;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;


public class Responder {

    public Responder(JmDNS jmdns, String filename) throws IOException {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(filename));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#") || line.trim().length() == 0) {
                    String name = line;
                    String type = reader.readLine();
                    String text = reader.readLine();
                    int port = Integer.parseInt(reader.readLine());
                    if (!type.endsWith("."))
                        type += ".";
                    if (!type.endsWith(".local."))
                        type += "local.";
                    jmdns.registerService(ServiceInfo.create(type, name, port, text));
                }
            }
        } finally {
            reader.close();
        }
    }

    public static void main(String[] args) throws IOException {
        new Responder(JmDNS.create(), args.length <= 0 ? "services.txt" : args[0]);
    }
}
