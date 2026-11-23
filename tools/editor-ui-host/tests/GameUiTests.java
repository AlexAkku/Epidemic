import epidemic.editor.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Production IPC qualification. Always use a disposable copy, except explicit install mode. */
public final class GameUiTests {
    static Bridge.Reply await(CompletableFuture<Bridge.Reply> future)throws Exception{return future.get(30,TimeUnit.SECONDS);}
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static String id(long value){return Long.toUnsignedString(value);}
    static void reject(CompletableFuture<Bridge.Reply> future,String reason)throws Exception{try{await(future);}catch(ExecutionException e){check(e.getCause().getMessage().contains(reason),e.getCause().toString());return;}throw new AssertionError("Accepted "+reason);}
    static Bridge.Reply ui(Bridge bridge,String...args)throws Exception{return await(bridge.call(44,args));}
    static Bridge.Document document(Bridge bridge,String name){return bridge.latest().snapshot().documents().stream().filter(d->d.name().equals(name)).findFirst().orElseThrow();}
    static GameUiModel.Document model(Bridge bridge,long document)throws Exception{return GameUiModel.document(ui(bridge,"inspect",id(document),"mock").ui().model());}
    static void importFont(Bridge bridge,Path source)throws Exception{
        var existing=bridge.latest().snapshot().assets().stream().filter(a->a.path().equals("Content/UI/Fonts/NotoSans.ttf")&&!a.trashed()).findFirst();
        boolean idle=false;for(int i=0;i<200;i++){if((await(bridge.call(26)).snapshot().flags()&16)==0){idle=true;break;}Thread.sleep(100);}check(idle,"UI setup asset jobs timeout");
        await(bridge.call(37,"UI/Fonts"));
        if(existing.isEmpty())await(bridge.call(18,id(bridge.latest().snapshot().assetRevision()),source.toAbsolutePath().toString(),"UI/Fonts/NotoSans.ttf"));
        for(int i=0;i<200;i++){var reply=await(bridge.call(26));if(reply.snapshot().assets().stream().anyMatch(a->a.path().equals("Content/UI/Fonts/NotoSans.ttf")&&!a.cookedKey().isEmpty()))return;Thread.sleep(50);}throw new AssertionError("Font import timeout");
    }
    static void click(Bridge bridge,long[] sequence,String caption)throws Exception{
        var reply=await(bridge.call(42));var frame=GameUiModel.frame(reply.ui().live());var widget=frame.nodes().stream().filter(n->n.text().equals(caption)).findFirst().orElseThrow();
        for(int type:new int[]{1,2})ui(bridge,"input",id(frame.session()),Integer.toString(type),(widget.x()+10)+","+(widget.y()+10)+",0","0","",id(++sequence[0]));
    }
    static double field(Bridge.Reply reply,long placement,String name){return Double.parseDouble(reply.runtime().entities().stream().filter(e->e.placement()==placement).findFirst().orElseThrow().fields().stream().filter(f->f.name().equals(name)).findFirst().orElseThrow().value());}
    static Bridge.Reply nextTick(Bridge bridge)throws Exception{long tick=bridge.latest().runtime().tick();for(int i=0;i<100;i++){Thread.sleep(10);var reply=await(bridge.call(42));if(reply.runtime().tick()>tick||reply.runtime().phase()==3)return reply;}throw new AssertionError("Native tick timeout");}
    public static void main(String[] args)throws Exception{
        if(args.length!=5)throw new IllegalArgumentException("install|verify|reopen backend project logs font");
        Path root=Path.of(args[2]).toAbsolutePath();
        try(var bridge=new Bridge(Path.of(args[1]).toAbsolutePath(),Path.of(args[3]).toAbsolutePath(),s->{},Runnable::run)){
            await(bridge.connect());await(bridge.call(2,root.resolve("Project.epidemicproj").toString()));
            check(bridge.latest().capabilities().contains("game-ui-authoring"),"Native UI capability missing");
            if(args[0].equals("install")){
                Files.createDirectories(root.resolve("Licenses"));Files.copy(Path.of(args[4]).toAbsolutePath().getParent().resolve("OFL.txt"),root.resolve("Licenses/NotoSans-OFL.txt"),StandardCopyOption.REPLACE_EXISTING);
                importFont(bridge,Path.of(args[4]));long font=bridge.latest().snapshot().assets().stream().filter(a->a.path().endsWith("UI/Fonts/NotoSans.ttf")).findFirst().orElseThrow().id();
                ui(bridge,"starter",id(font));await(bridge.call(6));System.out.println("PASS native UI Starter and imported font saved in canonical demo");return;
            }
            var hud=document(bridge,"UI/HUD");var menu=document(bridge,"UI/MainMenu");var flow=document(bridge,"UI/GameFlow");var before=model(bridge,hud.id());
            check(before.widgets().size()>=7,"HUD hierarchy missing");check(bridge.latest().ui().bindings().stream().anyMatch(b->b.field().equals("currency")),"Native field picker missing");
            check(!bridge.latest().ui().events().isEmpty(),"Native root Graph event picker missing");
            check(bridge.latest().ui().operations().stream().anyMatch(o->o.id().equals("gameplay.ui.signal.v1")),"Registered UI Signal operation missing");
            if(!args[0].equals("reopen")){
                var original=before.widgets().get(1);long revision=bridge.latest().snapshot().revision();
                ui(bridge,"set",id(hud.id()),id(original.id()),"text","Здоровье {value}");
                reject(bridge.callAt(bridge.latest().generation(),revision,44,"set",id(hud.id()),id(original.id()),"text","stale"),"stale_revision");
                reject(bridge.call(44,"set",id(hud.id()),id(original.id()),"parent",id(original.id())),"parent_cycle");
                await(bridge.call(7));check(model(bridge,hud.id()).equals(before),"UI Undo did not restore hierarchy/IDs");await(bridge.call(8));check(model(bridge,hud.id()).widgets().get(1).get("text").contains("Здоровье"),"UI Redo failed");
                ui(bridge,"add",id(hud.id()),"4",id(before.root()),"400","300");var added=model(bridge,hud.id()).widgets().getLast();
                ui(bridge,"delete",id(hud.id()),id(added.id()));check(model(bridge,hud.id()).widgets().size()==before.widgets().size(),"Native widget Delete failed");
                await(bridge.call(7));check(model(bridge,hud.id()).widgets().stream().anyMatch(w->w.id()==added.id()),"Delete Undo changed stable widget ID");
                ui(bridge,"copy",id(hud.id()),id(added.id()));ui(bridge,"paste",id(hud.id()),id(before.root()));check(model(bridge,hud.id()).widgets().size()==before.widgets().size()+2,"native copy/paste");
                await(bridge.call(7));await(bridge.call(7));await(bridge.call(6));
                await(bridge.call(15,"3","UI/Canvas Test"));var canvas=bridge.latest().snapshot().documents().stream().filter(d->d.name().equals("UI/Canvas Test")).findFirst().orElseThrow();
                for(int kind=1;kind<=14;kind++)ui(bridge,"add",id(canvas.id()),Integer.toString(kind),"1",Integer.toString(30+kind*20),"100");
                var controls=model(bridge,canvas.id());check(controls.widgets().size()==15,"widget registry incomplete");
                ui(bridge,"style-add",id(canvas.id()),"Shared QA Style");long style=model(bridge,canvas.id()).styles().getLast().id();long font=bridge.latest().ui().sampleFont();
                ui(bridge,"style-set",id(canvas.id()),id(style),"font",id(font));check(model(bridge,canvas.id()).styles().getLast().fields().get(2).equals(id(font)),"Shared style font reference lost");
                long image=bridge.latest().snapshot().assets().stream().filter(a->a.path().endsWith(".png")).findFirst().orElseThrow().id();
                reject(bridge.call(44,"style-set",id(canvas.id()),id(style),"font",id(image)),"ui.asset_type");
                ui(bridge,"style-set",id(canvas.id()),id(style),"image",id(image));check(model(bridge,canvas.id()).styles().getLast().fields().get(3).equals(id(image)),"Shared style image reference lost");
                var a=controls.widgets().get(1);var b=controls.widgets().get(2);ui(bridge,"reparent",id(canvas.id()),id(b.id()),id(a.id()));check(model(bridge,canvas.id()).widgets().stream().anyMatch(w->w.id()==b.id()&&w.parent()==a.id()),"Native widget Reparent failed");await(bridge.call(7));ui(bridge,"group",id(canvas.id()),id(a.id())+","+id(b.id()));var grouped=model(bridge,canvas.id());var group=grouped.widgets().getLast();check(grouped.widgets().stream().filter(w->w.parent()==group.id()).count()==2,"grouping");ui(bridge,"ungroup",id(canvas.id()),id(group.id()));check(model(bridge,canvas.id()).widgets().size()==15,"ungrouping");
                await(bridge.call(6));
            }
            ui(bridge,"inspect",id(menu.id()),"mock");await(bridge.call(13));var started=await(bridge.call(42));check(started.runtime().phase()==3,"Main Menu must pause native clock");var live=GameUiModel.frame(started.ui().live());check(live.nodes().stream().anyMatch(n->n.text().contains("Главное")),"Native main menu missing");
            reject(bridge.call(44,"set",id(menu.id()),"1","text","bad"),"playing_readonly");
            long[] sequence={0};click(bridge,sequence,"Начать");
            long gameSession=await(bridge.call(42)).runtime().session();ui(bridge,"input",id(gameSession),"3","0,0,0","87","",id(++sequence[0]));check(await(bridge.call(42)).runtime().inputY()!=0,"Native UI keyboard routing swallowed gameplay W");ui(bridge,"input",id(gameSession),"8","0,0,0","87","",id(++sequence[0]));check(await(bridge.call(42)).runtime().inputY()==0,"Native UI key-up did not release gameplay W");check(await(bridge.call(42)).runtime().phase()==2,"Start must resume native Runtime");
            long actor=GameUiModel.unsigned(before.widgets().stream().filter(w->w.get("bindingField").equals("currency")).findFirst().orElseThrow().get("bindingPlacement"));
            double money=field(await(bridge.call(42)),actor,"currency");click(bridge,sequence,"Получить 25");var earned=nextTick(bridge);
            check(field(earned,actor,"currency")==money+25,"UI award did not change authoritative currency exactly once");
            check(GameUiModel.frame(earned.ui().live()).tick()<=earned.runtime().tick(),"UI from future or partial tick");
            long savedRevision=earned.snapshot().revision();
            for(int i=0;i<30;i++){var frame=GameUiModel.frame(bridge.latest().ui().live());if(frame.nodes().stream().anyMatch(n->n.text().equals("Игра окончена")))break;click(bridge,sequence,"Получить урон · 7");nextTick(bridge);}
            check(GameUiModel.frame(await(bridge.call(42)).ui().live()).nodes().stream().anyMatch(n->n.text().equals("Игра окончена")),"Health zero did not route Game Over");
            click(bridge,sequence,"Начать заново");var restarted=await(bridge.call(42));check(restarted.runtime().session()!=gameSession&&restarted.snapshot().revision()==savedRevision,"Restart reused session or changed authoring");
            sequence[0]=0;click(bridge,sequence,"Начать");
            click(bridge,sequence,"Пауза");check(await(bridge.call(42)).runtime().phase()==3,"Pause overlay must pause native clock");click(bridge,sequence,"Продолжить");check(await(bridge.call(42)).runtime().phase()==2,"Resume from overlay");await(bridge.call(14));check(!await(bridge.call(42)).runtime().live(),"Stop leaked UI session");
            System.out.println("PASS IPC UI model/registry/history/stale/read-only/native Start-HUD-Pause-Resume-Stop and new-process Open");
        }
    }
}
