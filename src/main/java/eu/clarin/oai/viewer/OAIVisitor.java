/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package eu.clarin.oai.viewer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import static java.nio.file.FileVisitResult.CONTINUE;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/**
 *
 * @author menzowi
 */
public class OAIVisitor extends SimpleFileVisitor<Path> {
    
    protected String reqsDirName = "oai-pmh";
    protected Harvest harvest = null;
    protected int requests = 0;
    protected boolean failed = false;
    
    public OAIVisitor(Harvest harvest) {
        this.harvest = harvest;
    }
    
    public void setRequestsDirName(String reqsDirName) {
        this.reqsDirName = reqsDirName;
    }
    
    public boolean isFailed() {
        return failed;
    }

    /**
     * Check whether the file starts with an OAI-PMH or static Repository
     * response.  Harvested files can contain HTML (e.g. Anubis challenge
     * pages) instead of the expected XML; those are not OAI responses and
     * must be skipped without aborting the whole harvest.
     */
    private boolean isOAIResponse(Path file) {
        byte[] head = new byte[8192];
        try (InputStream in = Files.newInputStream(file)) {
            int n = in.read(head);
            if (n <= 0)
                return false;
            String s = new String(head, 0, n, StandardCharsets.ISO_8859_1);
            return s.contains("<OAI-PMH") || s.contains("<Repository");
        } catch (IOException ex) {
            System.err.println(ex);
            return false;
        }
    }

    @Override
    public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attr) {
        System.err.format("-- OAI Endpoint: %s%n", dir);
        Path loc = harvest.getDirectory().relativize(dir);
        Path name = dir.getName(dir.getNameCount()-1);
        if (!name.toString().equals(this.reqsDirName)) {
            System.out.format("SELECT api.insert_endpoint('%s');%n",name);
            System.out.format("INSERT INTO api.endpoint_harvest(harvest,endpoint,location) SELECT currval('api.harvest_id_seq'::regclass),endpoint.id,'%s' FROM api.endpoint WHERE endpoint.name = '%s';%n",loc,name);
        }
        requests = 0;
        return CONTINUE;
    }

    @Override
    public FileVisitResult visitFile(Path file,BasicFileAttributes attr) {
        if (file.toString().contains("DS_Store")) {
            return CONTINUE;
        }
        if (!isOAIResponse(file)) {
            System.err.format("ERROR: skipping non-OAI response: %s%n", file);
            return CONTINUE;
        }
        System.err.format("-- OAI Request: %s%n", file);
        Path loc = harvest.getDirectory().relativize(file);
        System.out.format("INSERT INTO api.request(endpoint_harvest,location) VALUES(currval('api.endpoint_harvest_id_seq'::regclass),'%s');%n",loc);
        OAIRequest request = new OAIRequest(file,loc,requests);
        if (!request.getRecords())
            failed = true;
        requests++;
        return CONTINUE;
    }
    
    // If there is some error accessing
    // the file, let the user know.
    // If you don't override this method
    // and an error occurs, an IOException 
    // is thrown.
    @Override
    public FileVisitResult visitFileFailed(Path file,IOException ex) {
        System.err.println(ex);
        failed = true;
        return CONTINUE;
    }
    
}
