package epidemic.editor;

import epidemic.u1.NativeViewport;
import java.awt.*;
import java.awt.event.*;
import java.awt.font.TextHitInfo;
import java.awt.im.InputMethodRequests;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.*;

/** Input transport only. Native Session owns focus, capture, values, actions and time. */
public final class GameUiInputRouter {
    public interface Sender {CompletableFuture<Bridge.Reply> send(String...arguments);}
    private static final AtomicLong SEQUENCE=new AtomicLong();
    private final NativeViewport canvas;
    private final Sender sender;
    private final Runnable releaseGameplay;
    private final ArrayDeque<String[]> queue=new ArrayDeque<>();
    private GameUiModel.Frame frame;
    private long session;
    private boolean captured,sending;
    private final Set<Integer> held=new HashSet<>();
    private char highSurrogate;
    public GameUiInputRouter(NativeViewport canvas,Sender sender,Runnable releaseGameplay){
        this.canvas=canvas;canvas.setFocusTraversalKeysEnabled(false);this.sender=sender;this.releaseGameplay=releaseGameplay;
        canvas.enableInputMethods(true);canvas.addInputMethodListener(new InputMethodListener(){
            public void inputMethodTextChanged(InputMethodEvent e){if(!textFocused())return;var text=e.getText();if(text!=null&&e.getCommittedCharacterCount()>0){var committed=new StringBuilder();char c=text.first();for(int i=0;i<e.getCommittedCharacterCount()&&c!=AttributedCharacterIterator.DONE;i++,c=text.next())committed.append(c);dispatch(4,0,0,0,0,committed.toString());}e.consume();}
            public void caretPositionChanged(InputMethodEvent e){if(textFocused())e.consume();}
        });
        canvas.inputMethodRequests(new InputMethodRequests(){
            public Rectangle getTextLocation(TextHitInfo offset){Point origin=canvas.isShowing()?canvas.getLocationOnScreen():new Point();var focused=frame==null?Optional.<GameUiModel.DrawNode>empty():frame.nodes().stream().filter(n->n.focused()&&n.kind()==9).findFirst();if(focused.isEmpty())return new Rectangle(origin.x+8,origin.y+8,1,24);var node=focused.get();double scale=Math.min(canvas.getWidth()/frame.width(),canvas.getHeight()/frame.height());return new Rectangle(origin.x+(int)((canvas.getWidth()-frame.width()*scale)/2+(node.x()+4)*scale),origin.y+(int)((canvas.getHeight()-frame.height()*scale)/2+(node.y()+node.height())*scale),1,Math.max(1,(int)(24*scale)));}
            public TextHitInfo getLocationOffset(int x,int y){return null;}
            public int getInsertPositionOffset(){return committed().length();}
            public AttributedCharacterIterator getCommittedText(int begin,int end,AttributedCharacterIterator.Attribute[] attributes){String text=committed();return new AttributedString(text.substring(Math.clamp(begin,0,text.length()),Math.clamp(end,Math.clamp(begin,0,text.length()),text.length()))).getIterator();}
            public int getCommittedTextLength(){return committed().length();}
            public AttributedCharacterIterator cancelLatestCommittedText(AttributedCharacterIterator.Attribute[] attributes){return null;}
            public AttributedCharacterIterator getSelectedText(AttributedCharacterIterator.Attribute[] attributes){return null;}
        });
    }
    private String committed(){return frame==null?"":frame.nodes().stream().filter(n->n.focused()&&n.kind()==9).map(GameUiModel.DrawNode::text).findFirst().orElse("");}
    public void refresh(Bridge.GameUi dto,Bridge.Snapshot snapshot){
        if(dto.live().isEmpty())return;
        try{var next=GameUiModel.frame(dto.live());if(next.session()!=session){queue.clear();captured=false;held.clear();highSurrogate=0;session=next.session();}frame=next;
            String root=snapshot!=null&&snapshot.storage()==2?java.nio.file.Path.of(snapshot.path()).getParent().toString():"";canvas.gameUi(root,dto.live());
        }catch(Exception e){System.err.println("Native UI DTO rejected: "+e.getMessage());}
    }
    public boolean pointer(MouseEvent event,int type){
        if(frame==null||session==0||frame.nodes().isEmpty())return false;
        long hit=canvas.uiPick(event.getX(),event.getY(),false);
        if((type==1||type==2)&&!javax.swing.SwingUtilities.isLeftMouseButton(event)){if(hit!=0)event.consume();return hit!=0;}
        boolean handled=captured||hit!=0;
        if(type==1){captured=hit!=0;handled=captured;if(captured)releaseGameplay.run();}
        if(handled||type==0||type==1){var point=canvas.uiPoint(event.getX(),event.getY());dispatch(type,point[0],point[1],0,0,"");}
        if(type==2)captured=false;
        if(handled)event.consume();return handled;
    }
    public boolean wheel(MouseWheelEvent event){if(frame==null||session==0)return false;long hit=canvas.uiPick(event.getX(),event.getY(),true);if(hit==0)return false;var point=canvas.uiPoint(event.getX(),event.getY());dispatch(5,point[0],point[1],-event.getPreciseWheelRotation(),0,"");event.consume();return true;}
    private boolean textFocused(){return frame!=null&&frame.nodes().stream().anyMatch(n->n.focused()&&n.kind()==9);}
    public boolean key(KeyEvent event,boolean down){
        if(frame==null||session==0||frame.nodes().isEmpty()||down&&(event.isControlDown()||event.isAltDown()||event.isMetaDown()))return false;
        int code=switch(event.getKeyCode()){case KeyEvent.VK_ENTER->13;case KeyEvent.VK_DELETE->46;default->event.getKeyCode();};if(code<1||code>255)return false;
        if(down){if(held.add(code))dispatch(3,0,0,0,code==KeyEvent.VK_TAB&&event.isShiftDown()?0x10009:code,"");}else if(held.remove(code))dispatch(8,0,0,0,code,"");event.consume();return true;
    }

    public boolean typed(KeyEvent event){if(frame==null||session==0||frame.nodes().isEmpty()||event.isControlDown()||event.isAltDown()||event.isMetaDown()||event.getKeyChar()<32)return false;char c=event.getKeyChar();if(Character.isHighSurrogate(c)){highSurrogate=c;event.consume();return true;}String text=Character.isLowSurrogate(c)&&highSurrogate!=0?new String(new char[]{highSurrogate,c}):String.valueOf(c);highSurrogate=0;dispatch(4,0,0,0,0,text);event.consume();return true;}
    public void blur(){held.clear();highSurrogate=0;if(session!=0)dispatch(6,0,0,0,0,"");captured=false;}
    private void dispatch(int type,double x,double y,double delta,int key,String text){
        String[] data={"input",Long.toUnsignedString(session),Integer.toString(type),x+","+y+","+delta,Integer.toString(key),text,Long.toUnsignedString(SEQUENCE.incrementAndGet())};
        if(type==0&&!queue.isEmpty()&&queue.getLast()[2].equals("0"))queue.removeLast();
        if(queue.size()>=24){queue.clear();captured=false;data=new String[]{"input",Long.toUnsignedString(session),"6","0,0,0","0","",Long.toUnsignedString(SEQUENCE.incrementAndGet())};}
        queue.addLast(data);pump();
    }
    private void pump(){if(sending||queue.isEmpty())return;String[] next=queue.removeFirst();sending=true;
        sender.send(next).whenComplete((reply,error)->javax.swing.SwingUtilities.invokeLater(()->{sending=false;if(error!=null){queue.clear();captured=false;held.clear();if(!next[2].equals("6")&&next[1].equals(Long.toUnsignedString(session)))dispatch(6,0,0,0,0,"");}pump();}));
    }
}
