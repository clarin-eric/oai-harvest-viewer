/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package eu.clarin.oai.viewer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 *
 * @author menzowi
 */
public class Harvest {
    
    Path dir = null;
    Path overview = null;
    String reqsDirName = "oai-pmh";
    String fmtsDirName = "results";
    String type = null;
    
    public Harvest(Path dir) {
        this.dir = dir.toAbsolutePath().normalize();
    }
    
    public Path getDirectory() {
        return dir;
    }
    
    public void setRequestDirName(String reqsDirName) {
        this.reqsDirName = reqsDirName;
    }
    
    public void setFormatsDirName(String fmtsDirName) {
        this.fmtsDirName = fmtsDirName;
    }
    
    public String getFormatsDirName() {
        return fmtsDirName;
    }

    public void setOverview(Path overview) {
        this.overview = overview;
    }
    
    public void setType(String type) {
        this.type = type;
    }
    
    public boolean crawl() {
        // begin transaction
        System.out.format("BEGIN;%n");
        System.err.format("-- OAI Harvest: %s%n", dir);
        System.out.format("INSERT INTO api.harvest(location,type) VALUES ('%s', '%s');%n", dir, type);
        try {
            // first crawl the OAI-PMH responses
            OAIVisitor visitor = new OAIVisitor(this);
            visitor.setRequestsDirName(reqsDirName);
            Files.walkFileTree(dir.resolve(reqsDirName),visitor);
            if (visitor.isFailed()) {
                System.err.println("FATAL: OAI parsing failed; aborting SQL generation.");
                return false;
            }
        } catch (IOException ex) {
            Logger.getLogger(Harvest.class.getName()).log(Level.SEVERE, null, ex);
            return false;
        }
        try {
            // second crawl the records
            RecordVisitor visitor = new RecordVisitor(this);
            Files.walkFileTree(dir.resolve(fmtsDirName),visitor);
        } catch (IOException ex) {
            Logger.getLogger(Harvest.class.getName()).log(Level.SEVERE, null, ex);
            return false;
        }
        // link en mass converted records to the OAI request
        System.out.format("SELECT api.link_harvest_records(currval('api.harvest_id_seq'::regclass));%n");
        // end transaction
        System.out.format("COMMIT;%n");
        // refresh materialized views
        System.out.format("SELECT api.insert_endpoint_info(currval('api.harvest_id_seq'::regclass));%n");
        System.out.format("SELECT api.insert_harvest_info(currval('api.harvest_id_seq'::regclass));%n");
        System.out.format("SELECT api.delete_old_data('%s');%n",type);
        System.out.format("REFRESH MATERIALIZED VIEW api.mv_endpoint_record;%n");
        System.out.format("REFRESH MATERIALIZED VIEW api.mv_endpoint_info;%n");
        System.out.format("REFRESH MATERIALIZED VIEW api.mv_harvest_info;%n");
        // run some checks
        System.out.format("SELECT api.check_harvests();%n");
        return true;
    }
    
}
