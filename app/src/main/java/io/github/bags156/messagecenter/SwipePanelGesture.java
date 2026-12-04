package io.github.bags156.messagecenter;

/** Only deliberate horizontal movement activates the edge control; vertical scrolling is left alone. */
final class SwipePanelGesture {
    static boolean opens(boolean right,float dx,float dy,float distance){return horizontal(right?-dx:dx,dy,distance);}
    static boolean closes(boolean right,float dx,float dy,float distance){return horizontal(right?dx:-dx,dy,distance);}
    private static boolean horizontal(float inward,float dy,float distance){return inward>=distance&&inward>Math.abs(dy)*1.5f;}
}
