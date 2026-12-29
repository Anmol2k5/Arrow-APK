package dev.arrow.qa.holdout;
import java.util.*;
public class BoardTest {
    static void require(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        Set<String> ids=new HashSet<String>();
        for(int seed:new int[]{7,32,105,222,419,637,811,1099,1256,43711}){
            Board b=new Board(seed);require(ids.add(b.resourcePackage()));
            b.search("not yet");require(b.dispatched()==0 && !b.select(b.goal()));
            b.openEntry();b.search("no matching item");require(b.cards().isEmpty());
            require(b.surface()==Board.Surface.RESULTS && !b.select(b.goal()));
            b.back();b.search(" ");require(b.surface()==Board.Surface.ENTRY);
            b.search(b.goal().substring(0,1));List<String> list=b.cards();require(list.contains(b.goal()));
            int n=b.dispatched(); b.rearrange();require(b.dispatched()==n);
            require(!b.select("unknown") && b.select(b.goal()) && b.selected().equals(b.goal()));
            require(b.surface()==Board.Surface.DETAILS && !b.select(b.goal()));
            b.back();require(b.surface()==Board.Surface.RESULTS && b.selected().isEmpty());
        }
        System.out.println("10 independent controlled Android Board factory/state cases passed (host JVM; not Arrow task execution)");
    }
}
