package io.github.bags156.messagecenter;

/** Pixel geometry shared by the camera-aligned pill and its on-device calibration preview. */
final class HourlyUnreadLayout {
    static final class Box {
        final int x, y, width, height, touchHeight, contentX, contentWidth, closeX, closeWidth;
        final boolean camera;
        Box(int x, int y, int w, int h, int touchHeight, int contentX, int contentWidth, int closeX, int closeWidth, boolean camera) {
            this.x=x; this.y=y; width=w; height=h; this.touchHeight=touchHeight;
            this.contentX=contentX; this.contentWidth=contentWidth; this.closeX=closeX; this.closeWidth=closeWidth; this.camera=camera;
        }
    }
    static int clamp(int value, int min, int max) { return Math.max(min, Math.min(value, Math.max(min, max))); }

    /** cutout is [left, top, right, bottom] in full-display coordinates, or null. */
    static Box place(int screenWidth, int screenHeight, int safeTop, int safeBottom, int edge, int touch,
                     int[] cutout, boolean aroundCamera, int width, int height, int offsetX, int offsetY) {
        boolean hasCamera=cutout!=null&&cutout[2]>cutout[0]&&cutout[3]>cutout[1],camera=aroundCamera&&hasCamera;
        int available=Math.max(1,screenWidth-2*edge);
        if(camera&&cutout[2]-cutout[0]+2*touch+4*edge>available){camera=false;safeTop=Math.max(safeTop,cutout[3]);}
        if(camera){width=Math.max(width,cutout[2]-cutout[0]+2*touch+4*edge);height=Math.max(height,cutout[3]-cutout[1]+edge);}
        width=clamp(width,1,available);height=clamp(height,1,Math.max(1,screenHeight-safeBottom-edge));
        int center=camera?(cutout[0]+cutout[2])/2:screenWidth/2;
        int x=clamp(center-width/2+offsetX,edge,screenWidth-edge-width);
        int top=camera?(cutout[1]+cutout[3]-height)/2:safeTop+edge;
        int touchHeight=Math.max(height,Math.min(touch,screenHeight));
        int y=clamp(top+offsetY,0,screenHeight-safeBottom-touchHeight-edge);
        int gapLeft=width,gapRight=width;
        camera=hasCamera&&y<cutout[3]&&y+height>cutout[1]&&x<cutout[2]&&x+width>cutout[0];
        if(camera){gapLeft=clamp(cutout[0]-x-edge,0,width);gapRight=clamp(cutout[2]-x+edge,0,width);}
        if(camera&&gapLeft<touch&&width-gapRight<touch){
            y=clamp(cutout[3]+edge,0,screenHeight-safeBottom-touchHeight-edge);camera=false;gapLeft=gapRight=width;
        }
        int closeWidth=Math.min(touch,width),closeX=width-closeWidth,contentX=edge,contentWidth;
        if(!camera)contentWidth=Math.max(0,closeX-2*edge);
        else if(width-gapRight>=closeWidth){
            int left=Math.max(0,gapLeft-2*edge),right=Math.max(0,closeX-gapRight-2*edge);
            if(left>=right)contentWidth=left;else{contentX=gapRight+edge;contentWidth=right;}
        }else{
            closeX=0;int left=Math.max(0,gapLeft-closeWidth-2*edge),right=Math.max(0,width-gapRight-2*edge);
            if(left>=right){contentX=closeWidth+edge;contentWidth=left;}else{contentX=gapRight+edge;contentWidth=right;}
        }
        return new Box(x,y,width,height,touchHeight,contentX,contentWidth,closeX,closeWidth,camera);
    }
}
