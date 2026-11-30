package epidemic.editor;

import java.io.IOException;
import java.util.*;

/** Immutable presentation decoding of the native v1 DTO. Never serialized back to authoring. */
public final class GameUiModel {
    private GameUiModel(){}
    public static final String[] KINDS={"Canvas","Panel","Text","Image","Button","Progress Bar","Slider","Checkbox","Dropdown","Input","Scroll View","Horizontal Layout","Vertical Layout","Grid Layout","Reusable Widget"};
    public static final String[] ACTIONS={"None","Go To Screen","Push Overlay","Back / Close Overlay","Pause","Resume","Restart Game","Quit Game","Graph / C# Event","Native Operation","Purchase Prefab","UI Signal"};
    public static final List<String> WIDGET_FIELDS=List.of(
        "id","parent","style","image","region","font","templateDocument","templateWidget","kind",
        "name","text","options","accessibility","localization","order","visible","enabled","clip","blocksInput","styleOverride",
        "x","y","width","height","anchorMinX","anchorMinY","anchorMaxX","anchorMaxY","pivotX","pivotY","minWidth","minHeight","maxWidth","maxHeight","rotation","padding","spacing","columns","sizeMode",
        "appearanceId","appearanceParent","appearanceFont","appearanceImage","appearanceName","background","foreground","border","hover","pressed","disabled","focus","fontSize","radius","stylePadding","styleSpacing",
        "bindingPlacement","bindingComponent","bindingPart","bindingField","twoWay","bindingNode","action","targetScreen","targetPlacement","targetPrefab","event","argument",
        "minimum","maximum","value","step","opacity","imageMode","textAlign","textOverflow","maxLength","maximumBindingPlacement","maximumBindingComponent","maximumBindingPart","maximumBindingField","maximumBindingTwoWay","maximumBindingNode","bindingTarget","overrides");
    public record Widget(List<String> fields){
        public Widget{fields=List.copyOf(fields);if(fields.size()!=84)throw new IllegalArgumentException("Widget DTO size");}
        public String get(String key){return fields.get(WIDGET_FIELDS.indexOf(key));}
        public long id(){return unsigned(fields.getFirst());}
        public long parent(){return unsigned(fields.get(1));}
        public int kind(){return Integer.parseInt(fields.get(8));}
        public String toString(){return get("name")+" · "+KINDS[kind()];}
    }
    public record Style(List<String> fields){public Style{fields=List.copyOf(fields);}public long id(){return unsigned(fields.getFirst());}public String toString(){return fields.get(4);}}
    public record Document(long id,long root,double width,double height,double safeArea,List<Widget> widgets,List<Style> styles){public Document{widgets=List.copyOf(widgets);styles=List.copyOf(styles);}}
    public record Screen(long id,long document,String name,double x,double y,boolean modal){public String toString(){return name;}}
    public record Transition(long id,long source,long target,long widget,String event,String predicate,int action,long placement){public String toString(){return event+" → "+ACTIONS[action];}}
    public record Flow(long id,long entry,List<Screen> screens,List<Transition> transitions){public Flow{screens=List.copyOf(screens);transitions=List.copyOf(transitions);}}
    public record DrawNode(long document,long widget,int kind,double x,double y,double width,double height,String text,boolean focused,boolean blocks,long image,long font){ }
    public record Frame(long session,long tick,double width,double height,boolean mock,boolean partial,List<DrawNode> nodes){public Frame{nodes=List.copyOf(nodes);}}
    public static Document document(String encoded)throws IOException {
        var in=new Tokens(encoded);in.tag("EPUI-DOCUMENT");in.version();long id=in.id(),root=in.id();double width=in.number(),height=in.number(),safe=in.number();
        var widgets=new ArrayList<Widget>();for(int n=in.count(512);n>0;--n)widgets.add(new Widget(in.fields(84)));
        var styles=new ArrayList<Style>();for(int n=in.count(128);n>0;--n)styles.add(new Style(in.fields(16)));in.end();return new Document(id,root,width,height,safe,widgets,styles);
    }
    public static Flow flow(String encoded)throws IOException {
        var in=new Tokens(encoded);in.tag("EPUI-FLOW");in.version();long id=in.id(),entry=in.id();var screens=new ArrayList<Screen>();
        for(int n=in.count(64);n>0;--n)screens.add(new Screen(in.id(),in.id(),in.next(),in.number(),in.number(),in.bool()));
        var transitions=new ArrayList<Transition>();for(int n=in.count(256);n>0;--n)transitions.add(new Transition(in.id(),in.id(),in.id(),in.id(),in.next(),in.next(),in.count(10),in.id()));in.end();return new Flow(id,entry,screens,transitions);
    }
    public static Frame frame(String encoded)throws IOException {
        var in=new Tokens(encoded);in.tag("EPUI-DRAW");in.version();long session=in.id(),tick=in.id();in.id();double width=in.number(),height=in.number();boolean mock=in.bool(),partial=in.bool();var nodes=new ArrayList<DrawNode>();
        for(int n=in.count(4096);n>0;--n){var f=in.fields(49);nodes.add(new DrawNode(unsigned(f.get(0)),unsigned(f.get(1)),Integer.parseInt(f.get(2)),number(f.get(3)),number(f.get(4)),number(f.get(5)),number(f.get(6)),f.get(27),f.get(38).equals("1"),f.get(44).equals("1"),unsigned(f.get(29)),unsigned(f.get(31))));}
        for(int n=in.count(1024);n>0;--n)in.fields(8);in.end();return new Frame(session,tick,width,height,mock,partial,nodes);
    }
    public static long unsigned(String text){return Long.parseUnsignedLong(text);}
    private static double number(String text)throws IOException {try{double v=Double.parseDouble(text);if(!Double.isFinite(v))throw new IOException("ui.game_dto_finite");return v;}catch(NumberFormatException e){throw new IOException("ui.game_dto_number",e);}}
    private static final class Tokens {
        final String source;int offset;
        Tokens(String source)throws IOException{if(source.length()>1024*1024)throw new IOException("ui.game_dto_limit");this.source=source;}
        String next()throws IOException {
            while(offset<source.length()&&Character.isWhitespace(source.charAt(offset)))offset++;
            if(offset==source.length())throw new IOException("ui.game_dto_truncated");
            var value=new StringBuilder();boolean quote=source.charAt(offset)=='"';if(quote)offset++;
            while(offset<source.length()){
                char c=source.charAt(offset++);
                if(quote&&c=='"')return value.toString();
                if(!quote&&Character.isWhitespace(c))return value.toString();
                if(quote&&c=='\\'){if(offset==source.length())throw new IOException("ui.game_dto_escape");c=source.charAt(offset++);}
                value.append(c);
            }
            if(quote)throw new IOException("ui.game_dto_quote");return value.toString();
        }
        List<String> fields(int count)throws IOException {var values=new ArrayList<String>();for(int i=0;i<count;i++)values.add(next());return List.copyOf(values);}
        void tag(String tag)throws IOException{if(!next().equals(tag))throw new IOException("ui.game_dto_type");}
        void version()throws IOException{if(!next().equals("1"))throw new IOException("ui.game_dto_version");}
        long id()throws IOException{try{return unsigned(next());}catch(NumberFormatException e){throw new IOException("ui.game_dto_id",e);}}
        int count(int limit)throws IOException{long n=id();if(n<0||n>limit)throw new IOException("ui.game_dto_count");return (int)n;}
        double number()throws IOException{return GameUiModel.number(next());}
        boolean bool()throws IOException{String n=next();if(!n.equals("0")&&!n.equals("1"))throw new IOException("ui.game_dto_bool");return n.equals("1");}
        void end()throws IOException{if(!source.substring(offset).isBlank())throw new IOException("ui.game_dto_trailing");}
    }
}
