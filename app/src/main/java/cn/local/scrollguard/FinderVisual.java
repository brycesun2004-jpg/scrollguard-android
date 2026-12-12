package cn.local.scrollguard;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;

/** Local, conservative fallback for WeChat Finder pages whose accessibility tree is empty. */
final class FinderVisual {
    enum State { UNKNOWN, VIDEO, COMMENTS }
    private static final double[] ACTION_ICON_X={.565,.685,.805,.925};
    private FinderVisual() {}

    static State classify(Bitmap image) {
        if(image==null || image.getWidth()<200 || image.getHeight()<400)return State.UNKNOWN;
        // The comments sheet is white across the middle and footer; the video controls have a dark footer.
        double middleWhite=fraction(image,.45,true);
        double footerWhite=fraction(image,.91,true);
        if(middleWhite>.70 && footerWhite>.70)return State.COMMENTS;
        if(hasVideoFooter(image))return State.VIDEO;
        double darkUpper=fraction(image,.78,false);
        double darkLower=fraction(image,.97,false);
        double contentDark=Math.min(fraction(image,.38,false),Math.min(fraction(image,.50,false),fraction(image,.62,false)));
        double headerDark=fraction(image,.08,false);
        if(headerDark>.80 && darkUpper>.70 && darkLower>.70 && contentDark<.85)return State.VIDEO;
        return State.UNKNOWN;
    }

    static String metrics(Bitmap image){return image==null?"no bitmap":image.getWidth()+"x"+image.getHeight()+" dark08="+fraction(image,.08,false)+" white45="+fraction(image,.45,true)+" white91="+fraction(image,.91,true)+" contentDark="+Math.min(fraction(image,.38,false),Math.min(fraction(image,.50,false),fraction(image,.62,false)))+" dark78="+fraction(image,.78,false)+" dark97="+fraction(image,.97,false);}

    private static boolean hasVideoFooter(Bitmap image) {
        // These outlines stay at the same positions when a portrait video fills the background.
        int w=image.getWidth(),h=image.getHeight();
        if(fraction(image,.97,false)<.85)return false;
        int startY=(int)(h*.917),endY=(int)(h*.944);
        int step=Math.max(1,w/300);
        for(double center:ACTION_ICON_X){
            int bright=0,dark=0,count=0;
            int left=(int)(w*(center-.030)),right=(int)(w*(center+.030));
            for(int y=startY;y<endY;y+=step){
                for(int x=left;x<right;x+=step){
                    int c=image.getPixel(x,y);
                    if(isDark(c))dark++;
                    if(Math.min(Color.red(c),Math.min(Color.green(c),Color.blue(c)))>155)bright++;
                    count++;
                }
                int gap=(int)(w*(center+.057));
                if(!isDark(image.getPixel(gap,y)))return false;
            }
            if(bright<count*.055||bright>count*.27||dark<count*.69)return false;
        }
        return true;
    }

    /** The expanded progress control shows a thin, bright segment starting at the left track edge. */
    static Rect seekBar(Bitmap image) {
        int w=image.getWidth(),h=image.getHeight();
        int left=(int)(w*.045),first=-1,last=-1;
        int sampleDistance=Math.max(2,w/80);
        for(int y=(int)(h*.900);y<(int)(h*.910);y++){
            int hits=0;
            for(int i=0;i<12;i++){
                int x=left+(int)(w*(.008+i*.005));
                int color=image.getPixel(x,y);
                int lo=Math.min(Color.red(color),Math.min(Color.green(color),Color.blue(color)));
                int hi=Math.max(Color.red(color),Math.max(Color.green(color),Color.blue(color)));
                int above=image.getPixel(x,y-sampleDistance);
                int aboveHi=Math.max(Color.red(above),Math.max(Color.green(above),Color.blue(above)));
                if(lo>175&&hi-lo<20&&lo-aboveHi>30)hits++;
            }
            if(hits>=10){
                if(first<0)first=y;
                last=y;
            }else if(first>=0)break;
        }
        if(first<0||last-first<Math.max(1,w/600)||last-first>w*.014)return null;
        return new Rect(left,first,w-left,last+1);
    }

    private static boolean isDark(int c){
        return Math.max(Color.red(c),Math.max(Color.green(c),Color.blue(c)))<65;
    }

    private static double fraction(Bitmap image,double yFraction,boolean white) {
        int w=image.getWidth(),y=Math.min(image.getHeight()-1,(int)(image.getHeight()*yFraction));
        int count=0,match=0;
        for(int x=w/20;x<w*19/20;x+=Math.max(1,w/120)){
            int c=image.getPixel(x,y),r=Color.red(c),g=Color.green(c),b=Color.blue(c);
            if(white ? Math.min(r,Math.min(g,b))>225 : Math.max(r,Math.max(g,b))<65)match++;
            count++;
        }
        return count==0?0:(double)match/count;
    }
}
