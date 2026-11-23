import epidemic.editor.Bridge;
import java.nio.file.*;
import java.util.concurrent.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** F-III.0 fixture bootstrap/roundtrip through the production private bridge.
 * Run verify on a disposable copy: native Open owns caches and writer locks.
 * F-III.1 extends this same fixture with UI. No audio/export is simulated here.
 */
public final class FiiiBaselineTests {
    private static Bridge.Reply await(CompletableFuture<Bridge.Reply> value) throws Exception {
        var reply=value.get(20,TimeUnit.SECONDS);
        if(!reply.error().isEmpty())throw new AssertionError(reply.error());
        return reply;
    }
    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=4||!java.util.Set.of("create","verify").contains(args[0]))
            throw new IllegalArgumentException("create|verify backend.exe project-directory log-directory");
        boolean create=args[0].equals("create");
        Path root=Path.of(args[2]).toAbsolutePath();
        if(create)Files.createDirectories(root.getParent());
        try(var bridge=new Bridge(Path.of(args[1]).toAbsolutePath(),Path.of(args[3]).toAbsolutePath(),state->{},Runnable::run)) {
            await(bridge.connect());
            if(create) {
                check(!Files.exists(root),"Never overwrite an existing project");
                await(bridge.call(3,root.toString(),"FIII_2D_Production_Demo"));
                await(bridge.call(43,"arena"));
                String[] files={"Turret.png","Enemy.png","Projectile.png"};
                String[] prefabs={"Arena Player Turret","Arena Enemy","Arena Projectile"};
                int[] colors={0xff4090ff,0xffe54b4b,0xffffcf40};
                Path images=Path.of(args[3]).toAbsolutePath().resolve("source-images");
                Files.createDirectories(images);
                for(int i=0;i<files.length;i++) {
                    var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
                    for(int y=2;y<14;y++)for(int x=2;x<14;x++)image.setRGB(x,y,colors[i]);
                    Path source=images.resolve(files[i]);
                    check(ImageIO.write(image,"png",source.toFile()),"PNG writer unavailable");
                    await(bridge.call(18,Long.toUnsignedString(bridge.latest().snapshot().assetRevision()),source.toString(),"FII_Arena/"+files[i]));
                    boolean ready=false;
                    for(int poll=0;poll<200;poll++) {
                        var reply=await(bridge.call(26));
                        final String name=files[i];
                        ready=reply.snapshot().assets().stream().anyMatch(a->a.path().equals("Content/FII_Arena/"+name)&&!a.cookedKey().isEmpty());
                        if(ready)break;
                        Thread.sleep(50);
                    }
                    check(ready,"Native import did not complete");
                    final String name=files[i],prefabName=prefabs[i];
                    var snapshot=bridge.latest().snapshot();
                    var asset=snapshot.assets().stream().filter(a->a.path().equals("Content/FII_Arena/"+name)).findFirst().orElseThrow();
                    var prefab=snapshot.documents().stream().filter(d->d.name().equals(prefabName)).findFirst().orElseThrow();
                    await(bridge.call(24,Long.toUnsignedString(snapshot.assetRevision()),Long.toUnsignedString(prefab.id()),Long.toUnsignedString(asset.id())));
                }
                await(bridge.call(6));
                System.out.println("PASS created native Arena fixture with cooked PNG bindings");
            } else {
                await(bridge.call(2,root.resolve("Project.epidemicproj").toString()));
                var snapshot=bridge.latest().snapshot();
                check(snapshot.title().equals("FIII_2D_Production_Demo"),"Wrong project");
                check(snapshot.documents().stream().filter(d->d.kind()==1).count()>=4,"Missing native Arena prefabs");
                check(snapshot.documents().stream().anyMatch(d->d.kind()==2),"Missing native Arena Graph");
                check(snapshot.assets().stream().filter(a->a.path().endsWith(".png")&&!a.cookedKey().isEmpty()).count()==3,"Missing cooked textures");
                if(snapshot.documents().stream().anyMatch(d->d.kind()==3))check(snapshot.assets().stream().anyMatch(a->a.path().endsWith("NotoSans.ttf")&&!a.cookedKey().isEmpty())&&Files.isRegularFile(root.resolve("Licenses/NotoSans-OFL.txt")),"UI fixture font/license missing");
                var graph=snapshot.documents().stream().filter(d->d.kind()==2).findFirst().orElseThrow();
                await(bridge.call(5,Long.toUnsignedString(graph.id()),graph.name()+" roundtrip"));
                await(bridge.call(6));
                await(bridge.call(10));
                await(bridge.call(2,root.resolve("Project.epidemicproj").toString()));
                check(bridge.latest().snapshot().documents().stream().anyMatch(d->d.id()==graph.id()&&d.name().endsWith(" roundtrip")),"Native transaction did not persist");
                await(bridge.call(13));
                var live=await(bridge.call(42)).runtime();
                check(live.live()&&live.phase()!=5&&live.entityCount()>0,"Native Arena did not start");
                await(bridge.call(41,"pause",Long.toUnsignedString(live.session())));
                long before=await(bridge.call(42)).runtime().tick();
                var stepped=await(bridge.call(41,"step",Long.toUnsignedString(live.session()))).runtime();
                check(stepped.tick()==before+1,"One native Step must advance exactly one tick");
                await(bridge.call(14));
                check(!await(bridge.call(42)).runtime().live(),"Stop retained a live session");
                System.out.println("PASS separate-process fixture Open, native transaction/Save/reopen, Arena Play/Pause/Step/Stop");
            }
        }
    }
}
