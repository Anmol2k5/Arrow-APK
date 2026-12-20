package com.arrowcompanion.fixture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** All inputs here are synthetic observations of this fixture's own visible widgets.
 * No global accessibility, gestures, UI automation APIs or screen capture are used. */
final class ObservationGate {
    private static final long TTL = 15_000;
    static final class Node {
        final String label;
        final int x,y,right,bottom,slot;
        Node(String label,int slot,int x,int y,int right,int bottom) {
            this.label=label; this.slot=slot; this.x=x; this.y=y; this.right=right; this.bottom=bottom;
        }
        boolean visible(){ return label!=null && !label.isEmpty() && label.length()<=64 && x<right && y<bottom; }
        @Override public boolean equals(Object o){
            if (!(o instanceof Node)) return false;
            Node n=(Node)o;
            return slot==n.slot && x==n.x && y==n.y && right==n.right && bottom==n.bottom && Objects.equals(n.label,label);
        }
        @Override public int hashCode(){return Objects.hash(label,slot,x,y,right,bottom);}
    }
    static final class Frame {
        final int scene,rotation,width,height;
        final long layoutGeneration;
        final List<Node> controls;
        Frame(int scene,int rotation,int width,int height,long generation,List<Node> controls){
            this.scene=scene;this.rotation=rotation;this.width=width;this.height=height;
            this.layoutGeneration=generation; this.controls=Collections.unmodifiableList(new ArrayList<>(controls));
        }
        boolean usable(){
            if (scene<0 || scene>2 || width<=0 || height<=0 || controls.size()>16 || rotation<0 || rotation>3) return false;
            java.util.HashSet<Integer> slots=new java.util.HashSet<>();
            for(Node n:controls) if(n==null || !n.visible() || !slots.add(n.slot))return false;
            return true;
        }
        @Override public boolean equals(Object o){
            if(!(o instanceof Frame))return false;
            Frame other=(Frame)o;
            return scene==other.scene && rotation==other.rotation && width==other.width && height==other.height &&
                layoutGeneration==other.layoutGeneration && controls.equals(other.controls);
        }
        @Override public int hashCode(){return Objects.hash(scene,rotation,width,height,layoutGeneration,controls);}
    }
    private final boolean agent;
    private boolean stopped;
    private int verified,guideProgress,expected=-1,manualExpected=-1;
    private Frame reviewed;
    private Node selected;
    private long expires;
    ObservationGate(boolean agent){this.agent=agent;}
    void invalidate(){reviewed=null; selected=null; expires=0; expected=-1; manualExpected=-1;}
    void stop(){invalidate();stopped=true;}
    int verified(){return verified;}
    int guideProgress(){return guideProgress;}
    Node find(Frame frame,String trustedGoalLabel,long time){
        invalidate();
        if(stopped || frame==null || (agent?verified:guideProgress)>=2 || frame.scene!=(agent?verified:guideProgress) || !frame.usable() || trustedGoalLabel==null)return null;
        Node match=null;
        for(Node n:frame.controls) if(trustedGoalLabel.equals(n.label)){
            if(match!=null)return null; match=n;
        }
        if(match==null)return null;
        reviewed=frame; selected=match; expires=time+TTL;
        return match;
    }
    boolean finishGuide(Frame fresh,long time){
        boolean ok=!agent && !stopped && reviewed!=null && reviewed.equals(fresh) && time<expires && time>=expires-TTL;
        invalidate(); return ok;
    }
    // The Android listener reached by an actual user tap takes this path directly.
    // It never mints or consumes an Agent dispatch approval.
    boolean chooseManual(Frame fresh,int tappedSlot,long time){
        boolean ok=!agent && !stopped && selected!=null && selected.slot==tappedSlot &&
            reviewed!=null && reviewed.equals(fresh) && time<expires && time>=expires-TTL;
        invalidate();
        if(ok)manualExpected=guideProgress+1;
        return ok;
    }
    boolean verifyManual(Frame fresh,int visibleScene){
        boolean ok=!agent && !stopped && manualExpected==guideProgress+1 && fresh!=null &&
            fresh.usable() && fresh.scene==manualExpected && visibleScene==manualExpected;
        invalidate();
        if(ok)guideProgress++;
        return ok;
    }
    Node confirm(Frame fresh,long time){
        Node result=selected;
        boolean ok=agent && !stopped && reviewed!=null && reviewed.equals(fresh) && time<expires && time>=expires-TTL;
        invalidate();
        if(!ok)return null;
        expected=verified+1;
        return result;
    }
    boolean verify(Frame fresh,int actuallyVisibleScene){
        boolean ok=!stopped && expected==verified+1 && fresh!=null && fresh.usable() &&
            fresh.scene==expected && actuallyVisibleScene==expected;
        invalidate();
        if(ok)verified++;
        return ok;
    }
}
