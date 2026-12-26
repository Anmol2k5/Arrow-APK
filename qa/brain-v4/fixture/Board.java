package dev.arrow.qa.holdout;

import java.util.*;

/** Fixture-owned truth. Does not depend on or communicate with the agent. */
final class Board {
    enum Surface { LIBRARY, ENTRY, RESULTS, DETAILS }
    static final String[] RECORDS = {"Copper beech", "Desert willow", "Lake iris", "Alpine lily",
        "Silver maple", "Golden poppy", "Cinder moth", "Meadow violet", "River alder", "Blue flax"};
    final int seed;
    private Surface surface=Surface.LIBRARY;
    private String query="",selected="";
    private int revision=0, dispatched=0;
    Board(int seed){ this.seed=seed; }
    Surface surface(){return surface;}
    String query(){return query;}
    String selected(){return selected;}
    int dispatched(){return dispatched;}
    int revision(){return revision;}
    String resourcePackage(){return "org.arrowqa.holdout.f"+Integer.toHexString(seed);}
    String navTitle(){return new String[]{"Browse entries","Catalog","सूची","Collection"}[seed%4];}
    String searchTitle(){return new String[]{"Search","Find a record","खोजें","Look up"}[seed%4];}
    String goal(){return RECORDS[seed%RECORDS.length];}
    void openEntry(){if(surface==Surface.LIBRARY){surface=Surface.ENTRY;dispatched++;revision++;}}
    void search(String q){if(surface!=Surface.ENTRY || q==null)return;
        q=q.trim();if(q.isEmpty() || q.length()>48)return;
        query=q;selected="";surface=Surface.RESULTS;dispatched++;revision++;}
    List<String> cards(){
        if(surface!=Surface.RESULTS)return Collections.emptyList();
        List<String> result=new ArrayList<String>();
        for(String r:RECORDS)if(r.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))result.add(r);
        Collections.shuffle(result,new Random(31L*seed+revision));
        return result;
    }
    boolean select(String label){if(surface!=Surface.RESULTS || !cards().contains(label))return false;
        selected=label;surface=Surface.DETAILS;dispatched++;revision++;return true;}
    void rearrange(){revision++;}
    void back(){
        if(surface==Surface.DETAILS){selected="";surface=Surface.RESULTS;}
        else if(surface==Surface.RESULTS){surface=Surface.ENTRY;}
        else if(surface==Surface.ENTRY){surface=Surface.LIBRARY;query="";}
        revision++;
    }
}
