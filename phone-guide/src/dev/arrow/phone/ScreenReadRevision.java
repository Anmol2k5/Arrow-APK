package dev.arrow.phone;

/** Main-thread latch for one already-approved read. Stores no screen or event content. */
public final class ScreenReadRevision {
    private int request=-1, window=-1;
    private boolean dirty;
    /** Geometry check for one selected window. No mapping across scaled or rotated frames. */
    public static boolean fits(int width,int height,long frameWidth,long frameHeight,
                               int left,int top,int right,int bottom){
        return width>0 && height>0 && width==frameWidth && height==frameHeight &&
            left>=0 && top>=0 && right>left && bottom>top && right<=width && bottom<=height;
    }
    public void begin(int generation,int windowId){request=generation; window=windowId;dirty=false;}
    public boolean active(int generation){return request>=0 &&request==generation;}
    public boolean fresh(int generation){return active(generation)&&!dirty;}
    public void changed(int generation,int eventWindow,boolean windowTransition){
        if(active(generation)&&(windowTransition||eventWindow==window||eventWindow<0)) dirty=true;
    }
}
