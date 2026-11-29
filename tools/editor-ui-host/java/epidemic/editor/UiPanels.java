package epidemic.editor;

import epidemic.u1.NativeViewport;
import java.awt.*;
import java.awt.event.*;
import java.awt.datatransfer.*;
import java.awt.dnd.*;
import java.util.*;
import java.util.List;
import java.util.function.*;
import javax.swing.*;
import javax.swing.tree.*;

/** Shared immutable snapshot reader and persistent UI views; no editable game model. */
public final class UiPanels {
    private GraphSceneDragCoordinator referenceDrag;
    private Bridge.RuntimeSession runtime=Bridge.RuntimeSession.empty();
    private final List<java.util.function.Consumer<Bridge.RuntimeSession>> runtimeReaders=new ArrayList<>();
    @FunctionalInterface public interface RuntimeCommand { java.util.concurrent.CompletableFuture<Bridge.Reply> execute(long connection,long generation,long session,String action,String[] arguments); }
    private RuntimeCommand runtimeCommand=(connection,generation,session,action,args)->java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("runtime.unavailable"));
    private java.util.function.BooleanSupplier runtimeBuild=()->false;
    public void runtimeBuild(java.util.function.BooleanSupplier source){runtimeBuild=source;}
    public void runtimeCommands(RuntimeCommand command){runtimeCommand=command;}
    private java.util.function.Function<String[],java.util.concurrent.CompletableFuture<Bridge.Reply>> uiCommands=args->java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Game UI unavailable"));
    private java.util.function.Function<String,JComponent> uiToolProvider=id->null;
    private final java.util.List<java.util.function.Consumer<Bridge.GameUi>> uiReaders=new ArrayList<>();
    private final Map<String,JPanel> uiToolHosts=new HashMap<>();
    public void gameUiCommands(java.util.function.Function<String[],java.util.concurrent.CompletableFuture<Bridge.Reply>> commands,java.util.function.Function<String,JComponent> tools){uiCommands=commands;uiToolProvider=tools;}
    public void gameUi(Bridge.GameUi data){graphTools.forEach(tool->tool.gameUi(data));uiReaders.forEach(reader->reader.accept(data));for(var entry:uiToolHosts.entrySet()){JComponent body=uiToolProvider.apply(entry.getKey());JPanel host=entry.getValue();if(body==null){if(host.getComponentCount()!=1||!(host.getComponent(0) instanceof JLabel)){host.removeAll();host.add(new JLabel("Open a UI Document or UI Flow"));host.revalidate();host.repaint();}}else if(host.getComponentCount()!=1||host.getComponent(0)!=body){host.removeAll();host.add(body);host.revalidate();host.repaint();}}}

    private final Deque<Bridge.RuntimeSession> runtimeHistory=new ArrayDeque<>();
    public void runtime(Bridge.RuntimeSession frame){if(runtime.session()!=0&&!runtime.trace().isEmpty()&&(runtime.session()!=frame.session()||runtime.connection()!=frame.connection()||runtime.generation()!=frame.generation())){runtimeHistory.addLast(runtime.eventsOnly());if(runtimeHistory.size()>4)runtimeHistory.removeFirst();}runtime=frame;runtimeReaders.forEach(reader->reader.accept(frame));}

    public void referenceDrag(GraphSceneDragCoordinator value){referenceDrag=value;}
    private final Catalog catalog;
    private final FeatureRegistry features;
    private final Consumer<Bridge.Document> openDocument;
    private final Consumer<Bridge.Selection> select;
    private final Runnable importPicker;
    private final Runnable cancelJobs;
    private final Consumer<Integer> createDocument;
    private BiConsumer<String,Bridge.Document> documentCommand=(action,doc)->{};
    private AssetDetails.PreviewLoader previewLoader;
    private Supplier<List<String>> projectFolders=List::of;
    private Consumer<String> newProjectFolder=path->{};
    public void projectFolderCommands(Supplier<List<String>> folders,Consumer<String> create){projectFolders=folders;newProjectFolder=create;}
    private java.util.function.BiConsumer<String,String> folderAction=(action,path)->{};
    public void folderActions(java.util.function.BiConsumer<String,String> action){folderAction=action;}
    private record ProjectFolderRow(String path){public String toString(){int slash=path.lastIndexOf('/');return path.substring(slash+1);}}
    private Consumer<String> newContentFolder;
    public void contentFolderCommands(Consumer<String> action){newContentFolder=action;}
    public void documentCommands(BiConsumer<String,Bridge.Document> action){documentCommand=action;}
    public void assetPreview(AssetDetails.PreviewLoader loader){previewLoader=loader;}
    private Function<ScalarInspector.Edit,java.util.concurrent.CompletableFuture<Bridge.Reply>> editField;
    private final List<ScalarInspector> inspectors=new ArrayList<>();
    private final List<GraphTools> graphTools=new ArrayList<>();
    private Supplier<List<java.nio.file.Path>> sourceFiles=List::of;
    private BiConsumer<java.nio.file.Path,Boolean> openSource=(path,with)->{};
    private Runnable newSource=()->{};
    private BiConsumer<String,java.nio.file.Path> sourceFileAction=(action,path)->{};
    public void sourceFileActions(BiConsumer<String,java.nio.file.Path> action){sourceFileAction=action;}
    private final List<Runnable> sourceRefreshers=new ArrayList<>();
    public void sourceCommands(Supplier<List<java.nio.file.Path>> files,BiConsumer<java.nio.file.Path,Boolean> open,Runnable create){sourceFiles=files;openSource=open;newSource=create;}
    public void refreshSources(){sourceRefreshers.forEach(Runnable::run);}

    private Consumer<Bridge.GraphTemplate> sourceNavigator=template->{};
    public void sourceNavigator(Consumer<Bridge.GraphTemplate> action){sourceNavigator=action;graphTools.forEach(g->g.sourceNavigator(action));}
    private BiConsumer<String,Long> assetCommand=(action,id)->{};
    public void assetCommands(BiConsumer<String,Long> action){assetCommand=action;}
    public record HierarchyEdit(long generation,long revision,String action,long document,long node,String argument) {}
    private Consumer<HierarchyEdit> hierarchyCommand=edit->{};
    private BooleanSupplier hierarchyAvailable=()->false;
    public void hierarchyCommands(BooleanSupplier available,Consumer<HierarchyEdit> action){
        hierarchyAvailable=available;
        hierarchyCommand=action;
    }
    public record ComponentEdit(long generation,long revision,long selectionRevision,String action,String argument) {}
    private Consumer<ComponentEdit> componentCommand=edit->{};
    private BooleanSupplier componentAvailable=()->false;
    public void componentCommands(BooleanSupplier available,Consumer<ComponentEdit> action){
        componentAvailable=available;
        componentCommand=action;
    }
    public record GestureEdit(long generation,long revision,int operation,List<String> arguments) {}
    private Function<GestureEdit,java.util.concurrent.CompletableFuture<Bridge.Reply>> gestureCommand=
        edit->java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Scene gestures unavailable"));
    private BooleanSupplier gesturesAvailable=()->false;
    private BooleanSupplier sceneResourcesAvailable=()->false;
    private BooleanSupplier systemsAvailable=()->false;
    public void sceneResources(BooleanSupplier available){sceneResourcesAvailable=available;}
    public void systemsCommands(BooleanSupplier available){systemsAvailable=available;}
    public void sceneGestures(BooleanSupplier available,Function<GestureEdit,java.util.concurrent.CompletableFuture<Bridge.Reply>> action){
        gesturesAvailable=available;
        gestureCommand=action;
    }
    private BooleanSupplier graphAvailable=()->false;
    private Function<GestureEdit,java.util.concurrent.CompletableFuture<Bridge.Reply>> graphCommand=edit->java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Graph unavailable"));
    public void graphCommands(BooleanSupplier available,Function<GestureEdit,java.util.concurrent.CompletableFuture<Bridge.Reply>> action){graphAvailable=available;graphCommand=action;}
    private long generation;
    private boolean interactive;
    private boolean documentCommandsEnabled;
    private final List<AbstractButton> assetButtons=new ArrayList<>();
    private final List<AbstractButton> documentButtons = new ArrayList<>();
    private final List<Runnable> authoringControls = new ArrayList<>();
    private final Map<String,JComponent> cache = new HashMap<>();
    private final Map<String,NativeViewport> nativeViews = new HashMap<>();
    private final List<Consumer<Bridge.Snapshot>> readers = new ArrayList<>();
    private final List<Consumer<Bridge.Snapshot>> structureReaders = new ArrayList<>();
    private final JTextArea console = new JTextArea(), problems = new JTextArea();
    private Consumer<RuntimeLogView.Link> runtimeNavigation=link->{};
    private final List<RuntimeLogView> runtimeLogs=new ArrayList<>();
    private final Deque<RuntimeLogView.Entry> logHistory=new ArrayDeque<>();
    public void runtimeNavigation(Consumer<RuntimeLogView.Link> action){runtimeNavigation=action;}
    private void history(String text,int severity){var entry=RuntimeLogView.authoringEntry(text,severity,snapshot,runtime);logHistory.addLast(entry);if(logHistory.size()>512)logHistory.removeFirst();runtimeLogs.forEach(view->view.replay(entry));}
    private Bridge.Snapshot snapshot;
    private boolean refreshing;
    public UiPanels(Catalog catalog, FeatureRegistry features, Consumer<Bridge.Document> open,
                    Consumer<Bridge.Selection> select, Runnable importPicker, Runnable cancelJobs,
                    Consumer<Integer> createDocument, Runnable renameDocument) {
        this.catalog = catalog; this.features = features; this.openDocument = open;
        this.select = select; this.importPicker = importPicker; this.cancelJobs = cancelJobs; console.setEditable(false);
        this.createDocument=createDocument;this.documentCommand=(action,doc)->{if(action.equals("rename"))renameDocument.run();};
    }
    public UiPanels(Catalog catalog,FeatureRegistry features,Consumer<Bridge.Document> open,Consumer<Bridge.Selection> select,Runnable importPicker,Runnable cancelJobs,Consumer<Integer> createDocument,Runnable renameDocument,Function<ScalarInspector.Edit,java.util.concurrent.CompletableFuture<Bridge.Reply>> editField){
        this(catalog,features,open,select,importPicker,cancelJobs,createDocument,renameDocument);this.editField=editField;
    }
    public void sessionState(long generation,boolean ready){
        this.generation=generation;interactive=ready;assetButtons.forEach(button->button.setEnabled(ready&&snapshot!=null&&snapshot.storage()==2&&!snapshot.playing()));
        for(var inspector:inspectors)inspector.refresh(generation,snapshot,ready);
        authoringControls.forEach(Runnable::run);
    }
    public java.util.concurrent.CompletableFuture<Void> flushDrafts(){
        var future=java.util.concurrent.CompletableFuture.allOf(inspectors.stream().map(ScalarInspector::flush).toArray(java.util.concurrent.CompletableFuture[]::new));
        for(var graph:graphTools)future=future.thenCompose(ignored->graph.flushDraft());return future;
    }
    public void cancelDrafts(long document){if(snapshot!=null&&snapshot.selection().document()==document)inspectors.forEach(ScalarInspector::cancelDrafts);graphTools.forEach(g->g.cancelDrafts(document));}
    public boolean hasDraft(long document){return inspectors.stream().anyMatch(inspector->inspector.hasDraft(document))||graphTools.stream().anyMatch(g->g.hasDraft(document));}
    public void documentCommandsEnabled(boolean enabled) {
        documentCommandsEnabled=enabled;documentButtons.forEach(button->button.setEnabled(enabled));
    }
    public NativeViewport nativeView(String id) { return nativeViews.get(id); }
    public Map<String,NativeViewport> nativeViews() { return Map.copyOf(nativeViews); }
    public void log(String text) {
        append(console,text);history(text,0);
    }
    public void problem(String text) {
        append(problems,text);append(console,text);history(text,text.toLowerCase(Locale.ROOT).contains("warning")||text.startsWith("WARN")?1:2);
    }
    private static void append(JTextArea output,String text) {
        output.append(text + "\n");
        if (output.getDocument().getLength() > 65536)
            try { output.getDocument().remove(0, output.getDocument().getLength() - 49152); }
            catch (javax.swing.text.BadLocationException error) { throw new IllegalStateException(error); }
    }
    public void refresh(Bridge.Snapshot value) {
        refresh(value,false);
    }
    public void refresh(Bridge.Snapshot value,boolean force) {
        if (!force&&Objects.equals(snapshot, value)) return;
        Bridge.Snapshot previous = snapshot;
        boolean structureChanged = previous == null || value == null || !previous.documents().equals(value.documents()) ||
            !previous.nodes().equals(value.nodes()) || !previous.assets().equals(value.assets()) ||
            !previous.contentFolders().equals(value.contentFolders());
        snapshot = value; refreshing = true;
        try {
            if (structureChanged) for (var reader : structureReaders) reader.accept(value);
            for (var reader : readers) reader.accept(value);
        }
        finally { refreshing = false; }
    }
    public JComponent view(String id) { return cache.computeIfAbsent(id, key->{
        var panel=create(key);
        // Docking geometry belongs to the user's splitters, not the current selection.
        panel.setMinimumSize(new Dimension(0,0));panel.setPreferredSize(new Dimension(280,320));
        return panel;
    }); }
    private void observe(Consumer<Bridge.Snapshot> reader) {
        readers.add(reader);boolean previous=refreshing;refreshing=true;
        try{reader.accept(snapshot);}finally{refreshing=previous;}
    }
    private void structure(Consumer<Bridge.Snapshot> reader) { structureReaders.add(reader); reader.accept(snapshot); }
    private JComponent create(String id) {
        String base = id.contains(":") ? id.substring(0, id.indexOf(':')) : id;
        if(base.equals("ui.palette")||base.equals("ui.inspector")||base.equals("ui.hierarchy")){var host=new JPanel(new BorderLayout());host.setMinimumSize(new Dimension(0,0));host.setPreferredSize(new Dimension(240,360));host.add(new JLabel("Open a UI Document or UI Flow"));uiToolHosts.put(base,host);return host;}

        if(Set.of("game.runtime.inspector","game.session").contains(base)){var inspector=new RuntimeInspector();runtimeReaders.add(inspector::refresh);inspector.refresh(runtime);return inspector;}
        if(base.equals("game.controls")){var controls=new RuntimeGameView((c,g,s,a,args)->runtimeCommand.execute(c,g,s,a,args),false);observe(value->controls.refresh(value,runtime));runtimeReaders.add(frame->controls.refresh(snapshot,frame));return controls;}
        if(base.equals("game.view")){
            var game=new RuntimeGameView((c,g,s,a,args)->runtimeCommand.execute(c,g,s,a,args));game.gameUiCommands(args->uiCommands.apply(args));uiReaders.add(data->game.gameUi(data,snapshot));nativeViews.put(id,game.viewport());observe(value->game.refresh(value,runtime));runtimeReaders.add(frame->game.refresh(snapshot,frame));return game;
        }
        if (Set.of("graph.palette","graph.inspector","graph.references","graph.variables").contains(base)) {
            var panel=new GraphTools(base,graphAvailable,()->generation,graphCommand);panel.sourceNavigator(sourceNavigator);graphTools.add(panel);observe(panel::refresh);return panel;
        }
        if(base.equals("type.registry")) {
            var model=new DefaultListModel<Bridge.ComponentType>();var list=new JList<Bridge.ComponentType>(model);
            list.setCellRenderer(new DefaultListCellRenderer(){{putClientProperty("html.disable",true);}public Component getListCellRendererComponent(JList<?> owner,Object value,int index,boolean selected,boolean focus){return super.getListCellRendererComponent(owner,value instanceof Bridge.ComponentType type?type.name()+" · "+Long.toUnsignedString(type.id()):value,index,selected,focus);}});
            observe(state->{var types=state==null?List.<Bridge.ComponentType>of():state.componentTypes();if(Collections.list(model.elements()).equals(types))return;var selected=list.getSelectedValue();model.clear();types.forEach(model::addElement);if(selected!=null)for(int i=0;i<model.size();i++)if(model.get(i).id()==selected.id())list.setSelectedIndex(i);});
            var root=new JPanel(new BorderLayout(6,6));root.add(new JLabel("Native component schemas · add through Inspector"),BorderLayout.NORTH);root.add(new JScrollPane(list));return root;
        }
        if (base.equals("project.explorer")) return explorer();
        if (base.equals("scene.hierarchy")) return hierarchy();
        if (base.equals("scene.systems")) return systems();
        if (base.equals("scene.editor")||base.equals("prefab.canvas")) return scene(id);
        if (base.equals("background.jobs")) {
            JPanel panel=Theme.island(new BorderLayout(6,6));
            panel.add(Theme.label("Bridge queue: at most 32 pending requests. Running mutations finish atomically.",true),BorderLayout.NORTH);
            JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT));
            actions.add(Theme.button("Cancel native imports",cancelJobs));
            actions.add(Theme.button("Watch Content…",()->assetCommand.accept("Watch",0L)));
            panel.add(actions,BorderLayout.SOUTH);
            JTextArea state=new JTextArea();
            observe(value->{StringBuilder rows=new StringBuilder("Native import queue: bounded to 128; one worker.\n");if(value!=null){rows.append((value.flags()&64)!=0?"Import queue: busy\n":"Import queue: idle\n");rows.append((value.flags()&32)!=0?"Content watch: on\n":"Content watch: off\n");long completed=value.assetState().events().stream().filter(e->e.job()>0&&e.kind()!=0).count();rows.append("Observed terminal import outcomes (last 64 events): ").append(completed).append("\n");}if(value!=null)for(var event:value.assetState().events())rows.append("Job ").append(event.job()).append(" · ").append(event.source()).append(" · ").append(new String[]{"Importing","Updated","Missing","Failed","Recovered","Cancelled"}[event.kind()]).append(" · ").append(event.diagnostic()).append('\n');if(!state.getText().contentEquals(rows)){int caret=state.getCaretPosition();state.setText(rows.toString());state.setCaretPosition(Math.min(caret,state.getDocument().getLength()));}});
            state.setEditable(false);state.setLineWrap(true);state.setWrapStyleWord(true);panel.add(state);return panel;
        }
        if(base.equals("graph.debugger")){var debugger=new RuntimeDebugger((c,g,s,a,args)->runtimeCommand.execute(c,g,s,a,args),link->runtimeNavigation.accept(link));debugger.seedHistory(runtimeHistory,snapshot);observe(value->debugger.refresh(runtime,value));runtimeReaders.add(frame->debugger.refresh(frame,snapshot));return debugger;}
        if(base.equals("profiler")){var profiler=new RuntimeProfiler(()->List.copyOf(nativeViews.values()),()->runtimeBuild.getAsBoolean());runtimeReaders.add(profiler::refresh);profiler.refresh(runtime);return profiler;}
        if(Set.of("console","problems","build.output").contains(base)){
            var view=new RuntimeLogView(base.equals("problems"),link->runtimeNavigation.accept(link));
            for(var frame:runtimeHistory)view.refresh(frame,snapshot);view.refresh(runtime,snapshot);for(var row:logHistory)view.replay(row);runtimeLogs.add(view);runtimeReaders.add(frame->view.refresh(frame,snapshot));return view;
        }
        if (base.equals("type.registry") || base.equals("scene.tools") || base.equals("inspector") || base.equals("prefab.editor") || base.equals("graph.inspector")) {
            JPanel panel = Theme.island(new BorderLayout(6, 6));
            JTextArea summary = new JTextArea(5, 20); summary.setEditable(false); summary.setLineWrap(true); summary.setWrapStyleWord(true);
            summary.setFont(UIManager.getFont("Label.font"));
            observe(value -> {
                if(value==null){summary.setText("Select a project or object");return;}
                var selection=value.selection();
                String document=value.documents().stream().filter(doc->doc.id()==selection.document())
                    .map(doc->doc.name()+" · document revision "+doc.revision()).findFirst().orElse(value.title());
                String scope=switch(selection.kind()){
                    case 1->value.nodes().stream().anyMatch(node->node.selection().equals(selection)&&node.prefab()!=0)
                        ?"Prefab placement · edit a field to override it on this instance"
                        :"Scene entity";
                    case 2,5->"Prefab definition";
                    case 7->"Linked Prefab · inherited values. Open Linked Definition to edit.";
                    default->"Authoring selection";
                };
                summary.setText(document+"\n"+scope+"\nDocument ID: "+unsigned(selection.document())+
                    "\nElement ID: "+unsigned(selection.element()));
            });
            JPanel fields=new JPanel(new BorderLayout());Map<String,JComponent> forms=new HashMap<>();
            observe(value->{
                String schema=base.equals("prefab.editor")?"owners.prefab-definition":base.equals("graph.inspector")?"graph.inspector":base.equals("type.registry")?"code.types":"owners.project";
                if((base.equals("inspector")||base.equals("scene.tools"))&&value!=null&&value.selection().document()!=0){
                    schema=switch(value.selection().kind()){
                        case 1->"owners.entity";case 2,5->"owners.prefab-definition";case 3,4->"graph.inspector";
                        default->value.documents().stream().filter(d->d.id()==value.selection().document()).findFirst().map(d->switch(d.kind()){case 0->"owners.scene";case 1->"owners.prefab-definition";default->"graph.inspector";}).orElse("owners.project");
                    };
                }
                if(!schema.equals(fields.getClientProperty("schema.id"))){fields.putClientProperty("schema.id",schema);fields.removeAll();fields.add(forms.computeIfAbsent(schema,key->InspectorForms.fixed(catalog,features,key)));fields.revalidate();fields.repaint();}
            });
            panel.add(summary, BorderLayout.NORTH);
            if(!base.equals("type.registry")){
                ScalarInspector inspector=new ScalarInspector(request->editField==null?java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Native Inspector unavailable")):editField.apply(request),
                    request->gestureCommand.apply(new GestureEdit(request.generation(),request.revision(),31,List.of(unsigned(request.selectionRevision()),request.key()))));
                inspectors.add(inspector);observe(value->inspector.refresh(generation,value,interactive));panel.add(inspector);
                JPanel actions=new JPanel();
                actions.setLayout(new BoxLayout(actions,BoxLayout.Y_AXIS));
                var components=componentActions();var resources=resourceActions();var componentSection=Theme.section("Components",components,true,open->{});var resourceSection=Theme.section("Resources / Prefab",resources,true,open->{});actions.add(componentSection);actions.add(resourceSection);observe(value->{componentSection.setVisible(components.isVisible());resourceSection.setVisible(resources.isVisible());});
                panel.add(actions,BorderLayout.SOUTH);
            }else panel.add(fields);
            return panel;
        }
        if (base.equals("settings.editor")) return InspectorForms.gallery(catalog, features);
        if (base.equals("asset.details") || base.equals("asset.references")) {
            AssetDetails details=new AssetDetails(base.equals("asset.references"),idValue->{if(snapshot!=null){var doc=snapshot.documents().stream().filter(d->d.id()==idValue).findFirst();if(doc.isPresent())openDocument.accept(doc.get());else if(snapshot.assets().stream().anyMatch(asset->asset.id()==idValue))select.accept(new Bridge.Selection(6,0,idValue));}},previewLoader);
            observe(details::refresh);return details;
        }
        JPanel panel = Theme.island(new BorderLayout(6, 6));
        JLabel title = Theme.label(catalog.panel(id).label(), false); title.setFont(title.getFont().deriveFont(Font.BOLD, 18)); panel.add(title, BorderLayout.NORTH);
        JPanel content = new JPanel(new BorderLayout(6, 6));
        JTextArea explanation = new JTextArea("Choose a document or object.\nThis UI shell is available; its backend actions remain planned.\n");
        explanation.setFont(UIManager.getFont("Label.font"));
        explanation.setEditable(false); explanation.setLineWrap(true); explanation.setWrapStyleWord(true);
        if (base.equals("graph.editor")) {
            explanation.append("Graph canvas: zoom / pan / typed ports / links — F3.\nPort → Scene drag affordance — F3, disabled; no references are created.\n");
            JToolBar toolbar = new JToolBar(); toolbar.setFloatable(false);
            for (String action : new String[]{"Add Node", "Connect", "Compile", "Debug", "Port → Scene"}) toolbar.add(features.plannedButton("graph." + action, action, "F3"));
            content.add(toolbar, BorderLayout.NORTH);
        } else if (base.equals("code.space")) explanation.append("Source tree, code tabs, symbols, search and compile diagnostics — F4.\n");
        else if (base.equals("game.view")) observe(value->explanation.setText(
            "Play session: "+(value!=null&&value.playing()?"active":"stopped")+".\n"+
            "Play / Stop use the project toolbar (F8). Game View preview and advanced controls remain planned.\n"));
        else if (base.equals("agent.workspace")) explanation.append("Prompt, context, proposed edits, diff, review/approve, validation and logs — F10.\n");
        String initial = switch (base) {
            case "graph.palette" -> "graph.palette";
            case "graph.variables", "graph.references", "graph.editor" -> "graph.inspector";
            case "game.view", "game.controls" -> "game.controls";
            case "game.runtime.inspector", "game.session" -> "game.runtime";
            case "code.space", "code.symbols" -> "code.space";
            case "code.properties", "code.references" -> "code.types";
            case "ui.palette", "ui.canvas", "ui.inspector" -> "ui.widgets";
            case "ui.flow" -> "ui.flow";
            case "animation.editor", "animation.properties", "animation.timeline" -> "assets.animation-clip";
            case "sprite.editor" -> "assets.sprite-sheet";
            case "tilemap.editor" -> "assets.tilemap";
            case "material.editor" -> "assets.material-2d";
            case "audio.editor" -> "assets.audio-mixer";
            case "build.editor" -> "build.settings";
            case "profiler" -> "profile.metrics";
            case "graph.debugger" -> "debug.trace";
            case "scene.tools", "scene.layers", "scene.systems" -> "scene.tools";
            case "settings.project" -> "settings.project";
            case "agent.workspace" -> "agent.workspace";
            default -> "inspector.types";
        };
        JComponent presentation = new JScrollPane(explanation);
        if (Set.of("graph.editor","ui.flow","ui.canvas","prefab.canvas","animation.editor","sprite.editor","tilemap.editor","material.editor").contains(base)) {
            JPanel canvas = new JPanel(new BorderLayout(6,6));
            canvas.add(explanation,BorderLayout.NORTH); canvas.add(new ShellCanvas(base)); presentation=canvas;
        }
        JSplitPane details = new JSplitPane(JSplitPane.VERTICAL_SPLIT, presentation, InspectorForms.fixed(catalog, features, initial));
        details.setResizeWeight(.3); details.setBorder(null); content.add(details, BorderLayout.CENTER);
        panel.add(content); return panel;
    }
    private JComponent scene(String id) {
        JPanel panel = Theme.island(new BorderLayout(6, 6));
        JToolBar tools = new JToolBar(); tools.setFloatable(false);tools.setLayout(new FlowLayout(FlowLayout.LEADING,3,0));tools.setBorder(BorderFactory.createEmptyBorder(2,2,2,2));
        boolean sceneEditor=id.startsWith("scene.editor");
        JButton fit=new JButton("Fit"),reset=new JButton("Reset");reset.setToolTipText("Reset selected Transform");
        JCheckBox snap=new JCheckBox("Snap"),grid=new JCheckBox("Grid",true);snap.setToolTipText("Snap to 1 unit");
        var toolButtons=new ArrayList<JToggleButton>();
        if(sceneEditor){
            tools.add(fit);
            ButtonGroup modes=new ButtonGroup();
            for(String label:List.of("Move","Rotate","Scale")){
                var button=new JToggleButton(label);modes.add(button);tools.add(button);toolButtons.add(button);
            }
            toolButtons.getFirst().setSelected(true);
            tools.add(grid);tools.add(snap);tools.add(reset);
        }
        for(Component child:tools.getComponents())if(child instanceof AbstractButton button){button.putClientProperty("JButton.buttonType","toolBarButton");button.setMargin(new Insets(2,5,2,5));button.setFont(button.getFont().deriveFont(11f));button.setFocusable(false);}
        panel.add(tools, BorderLayout.NORTH);
        try {
            NativeViewport viewport = new NativeViewport(); nativeViews.put(id, viewport); panel.add(viewport, BorderLayout.CENTER);
            fit.addActionListener(e->viewport.fit());
            grid.addActionListener(e->viewport.grid(grid.isSelected()));
            if(sceneEditor){
                var mouse=new SceneInput(id,viewport,snap);
                viewport.addMouseListener(mouse);viewport.addMouseMotionListener(mouse);viewport.addMouseWheelListener(mouse);
                if(!GraphicsEnvironment.isHeadless())installSceneDrop(id,viewport);
                viewport.addKeyListener(new KeyAdapter(){
                    @Override public void keyPressed(KeyEvent e){if(e.getKeyCode()==KeyEvent.VK_ESCAPE){mouse.cancel();e.consume();}}
                });
                installSceneKeys(viewport,()->sceneDocument(id,snapshot),()->snapshot==null?0:snapshot.selection().kind()==1?snapshot.selection().element():0);
                viewport.addFocusListener(new FocusAdapter(){@Override public void focusLost(FocusEvent e){mouse.cancel();}});
                viewport.addHierarchyListener(e->{if(!viewport.isShowing()){mouse.cancel();if(referenceDrag!=null)referenceDrag.cancelFor(viewport);}});
                viewport.addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){mouse.cancel();}});
                for(int index=0;index<toolButtons.size();index++){
                    int mode=index;
                    toolButtons.get(index).addActionListener(e->{mouse.cancel();mouse.tool=mode;viewport.tool(mode);});
                }
                Runnable availability=()->{
                    boolean enabled=interactive&&snapshot!=null&&!snapshot.playing()&&gesturesAvailable.getAsBoolean();
                    toolButtons.forEach(button->button.setEnabled(enabled));
                    snap.setEnabled(enabled);
                    reset.setEnabled(enabled&&snapshot.selection().kind()==1&&snapshot.selection().document()==sceneDocument(id,snapshot));
                };
                authoringControls.add(availability);observe(value->availability.run());
                reset.addActionListener(e->{
                    if(reset.isEnabled())gestureCommand.apply(new GestureEdit(generation,snapshot.revision(),31,List.of(unsigned(snapshot.selectionRevision()))));
                });
            }
        } catch (LinkageError unavailable) { panel.add(Theme.label("Native viewport unavailable: " + unavailable.getMessage(), true)); }
        observe(value->{
            NativeViewport viewport=nativeViews.get(id);
            if(viewport==null||value==null)return;
            long document=sceneDocument(id,value);
            if(value.storage()==2)viewport.projectScene(java.nio.file.Path.of(value.path()).getParent().toString(),value.assetState().sprites().stream().filter(sprite->sprite.document()==document).toList());
            if(sceneEditor)viewport.projectItems(document,value.selection().kind()==1&&value.selection().document()==document?value.selection().element():0,
                value.sceneItems().stream().filter(item->item.document()==document).toList());
        });
        JLabel selection=Theme.label(sceneEditor?"Middle drag to pan · Wheel to zoom":"Prefab root preview",true);
        observe(value->{
            if(value==null){selection.setText("No Project");return;}
            var selected=value.selection();
            String name=value.nodes().stream().filter(node->node.selection().equals(selected)).map(Bridge.Node::label)
                .findFirst().orElse("Selection");
            selection.setText(name+" ["+unsigned(selected.element())+"]"+(sceneEditor?" · Middle drag to pan · Wheel to zoom":" · Prefab root preview"));
        });
        panel.add(selection, BorderLayout.SOUTH);
        return panel;
    }
    private static long sceneDocument(String id,Bridge.Snapshot snapshot){
        return id.contains(":")?Long.parseUnsignedLong(id.substring(id.indexOf(':')+1)):snapshot.entry();
    }
    private final class SceneInput extends MouseAdapter {
        private final String panel;
        private final NativeViewport viewport;
        private final JCheckBox snap;
        private Point pan;
        private GestureEdit active;
        private boolean pending;
        private int tool;
        SceneInput(String panel,NativeViewport viewport,JCheckBox snap){this.panel=panel;this.viewport=viewport;this.snap=snap;}
        @Override public void mousePressed(MouseEvent e){
            viewport.requestFocusInWindow();
            if(referenceDrag!=null&&e.isAltDown()&&SwingUtilities.isLeftMouseButton(e)&&canEditHierarchy()) {
                long picked=viewport.pick(e.getX(),e.getY());
                if(picked!=0)referenceDrag.startScene(viewport,sceneDocument(panel,snapshot),picked,e);
                e.consume();return;
            }
            if(SwingUtilities.isMiddleMouseButton(e)&&active==null)pan=e.getPoint();
            if(!SwingUtilities.isLeftMouseButton(e)||snapshot==null||snapshot.playing()||!interactive)return;
            long document=sceneDocument(panel,snapshot);
            var point=viewport.pointer(e.getX(),e.getY());
            if(gesturesAvailable.getAsBoolean()&&point.length==10&&point[7]!=0&&
                snapshot.selection().kind()==1&&snapshot.selection().document()==document){
                var edit=new GestureEdit(generation,snapshot.revision(),32,List.of("begin",unsigned(document),
                    tool+":"+unsigned(snapshot.selectionRevision()),Double.toString(point[0]),Double.toString(point[1]),
                    Double.toString(point[2]),Double.toString(point[3]),point[4]+","+point[5]+","+point[6]));
                active=edit;
                gestureCommand.apply(edit).whenComplete((reply,error)->SwingUtilities.invokeLater(()->{
                    if(error!=null&&active==edit)active=null;
                }));
                return;
            }
            long picked=viewport.pick(e.getX(),e.getY());
            select.accept(new Bridge.Selection(picked==0?0:1,document,picked));
        }
        @Override public void mouseDragged(MouseEvent e){
            if(pan!=null){
                viewport.pan(e.getX()-pan.x,e.getY()-pan.y);
                pan=e.getPoint();
            }else if(active!=null&&!pending){
                var edit=motion("move",e);
                if(edit==null)return;
                pending=true;
                gestureCommand.apply(edit).whenComplete((reply,error)->SwingUtilities.invokeLater(()->pending=false));
            }
        }
        @Override public void mouseReleased(MouseEvent e){
            if(SwingUtilities.isMiddleMouseButton(e))pan=null;
            if(!SwingUtilities.isLeftMouseButton(e)||active==null)return;
            var edit=motion("commit",e);
            if(edit==null)cancel();
            else {active=null;gestureCommand.apply(edit);}
        }
        @Override public void mouseWheelMoved(MouseWheelEvent e){
            e.consume();
            if(active==null)viewport.zoom(e.getX(),e.getY(),-e.getPreciseWheelRotation());
        }
        private GestureEdit motion(String action,MouseEvent e){
            var point=viewport.pointer(e.getX(),e.getY());
            return point.length!=10?null:new GestureEdit(active.generation(),active.revision(),32,
                List.of(action,Double.toString(point[0]),Double.toString(point[1]),snap.isSelected()?"1":"0"));
        }
        void cancel(){
            pan=null;
            if(active!=null){
                var edit=active;active=null;
                gestureCommand.apply(new GestureEdit(edit.generation(),edit.revision(),32,List.of("cancel")));
            }
        }
    }
    private JComponent explorer() {
        JPanel panel = Theme.island(new BorderLayout(4, 4));
        JTextField search = new JTextField(); search.setToolTipText("Search documents / assets");
        JLabel breadcrumb = Theme.label("Project / Content", true);
        JTree tree = new JTree(new DefaultMutableTreeNode("Choose a project")); tree.setName("project.explorer.tree"); tree.setRootVisible(true);
        tree.setCellRenderer(new DefaultTreeCellRenderer(){public Component getTreeCellRendererComponent(JTree owner,Object value,boolean selected,boolean expanded,boolean leaf,int row,boolean focus){
            super.getTreeCellRendererComponent(owner,value,selected,expanded,leaf,row,focus);Object item=((DefaultMutableTreeNode)value).getUserObject();
            if(item instanceof ProjectFolderRow||item instanceof FolderRow)setIcon(expanded?getOpenIcon():getClosedIcon());return this;
        }});
        tree.setEditable(true);tree.setCellEditor(new DefaultTreeCellEditor(tree,(DefaultTreeCellRenderer)tree.getCellRenderer()){
            @Override public boolean isCellEditable(java.util.EventObject event){var path=tree.getSelectionPath();var item=path==null?null:explorerItem(((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject());return event==null&&explorerWritable()&&item!=null&&explorerEditable(item);}
            @Override public Component getTreeCellEditorComponent(JTree owner,Object value,boolean selected,boolean expanded,boolean leaf,int row){var item=explorerItem(((DefaultMutableTreeNode)value).getUserObject());return super.getTreeCellEditorComponent(owner,item==null?value:new DefaultMutableTreeNode(item.path().substring(item.path().lastIndexOf('/')+1)),selected,expanded,leaf,row);}
        });
        JPanel header = new JPanel(new BorderLayout(4, 4)); header.add(search, BorderLayout.NORTH); header.add(breadcrumb, BorderLayout.SOUTH);
        JComboBox<String> mode=new JComboBox<>(new String[]{"Tree","List","Grid"});
        JCheckBox internal=new JCheckBox("Show Internal (read-only)");
        JPanel options=new JPanel(new BorderLayout());options.add(mode,BorderLayout.WEST);options.add(internal);header.add(options,BorderLayout.CENTER);
        DefaultListModel<Object> listing=new DefaultListModel<>();JList<Object> list=new JList<>(listing);
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        CardLayout cards=new CardLayout();JPanel browser=new JPanel(cards);browser.add(new JScrollPane(tree),"Tree");browser.add(new JScrollPane(list),"List");
        mode.addActionListener(e->{boolean grid=mode.getSelectedItem().equals("Grid");list.setLayoutOrientation(grid?JList.HORIZONTAL_WRAP:JList.VERTICAL);list.setVisibleRowCount(grid?-1:0);list.setFixedCellWidth(grid?220:-1);list.setFixedCellHeight(grid?64:-1);cards.show(browser,mode.getSelectedItem().equals("Tree")?"Tree":"List");});
        list.addListSelectionListener(e->{if(refreshing||e.getValueIsAdjusting())return;Object row=list.getSelectedValue();if(row instanceof AssetRow asset)select.accept(new Bridge.Selection(6,0,asset.asset().id()));else if(row instanceof DocRow doc)select.accept(new Bridge.Selection(0,doc.document().id(),0));});
        panel.add(header, BorderLayout.NORTH); panel.add(browser);
        JPanel buttons = new JPanel(new GridLayout(0, 2, 4, 4));
        JButton importButton=Theme.button("Import…",importPicker);assetButtons.add(importButton);buttons.add(importButton);
        Supplier<Object> selectedRow=()->mode.getSelectedItem().equals("Tree")
            ?(tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node?node.getUserObject():null):list.getSelectedValue();
        JButton watch=Theme.button("Watch Content…",()->assetCommand.accept("Watch",0L));assetButtons.add(watch);buttons.add(watch);
        Runnable updateAssetActions=()->{};
        authoringControls.add(updateAssetActions);
        mode.addActionListener(event->updateAssetActions.run());
        list.addListSelectionListener(event->updateAssetActions.run());
        tree.addTreeSelectionListener(event->updateAssetActions.run());
        panel.add(buttons, BorderLayout.SOUTH);
        Set<String> shownFolders=new HashSet<>();
        Runnable rebuild = () -> {
            DefaultMutableTreeNode root = new DefaultMutableTreeNode(snapshot == null ? "Choose a project" : snapshot.title());
            DefaultMutableTreeNode docs = new DefaultMutableTreeNode(new ProjectFolderRow("Documents")), assets = new DefaultMutableTreeNode(new FolderRow("")); root.add(docs); root.add(assets); var scripts=new DefaultMutableTreeNode(new ProjectFolderRow("Scripts"));root.add(scripts);
            Map<String,DefaultMutableTreeNode> projectDirs=new LinkedHashMap<>();projectDirs.put("",root);projectDirs.put("Documents",docs);projectDirs.put("Scripts",scripts);
            for(String path:projectFolders.get())if(!path.equals("Content")&&!path.startsWith("Content/"))projectFolder(projectDirs,path);
if(internal.isSelected())root.add(new DefaultMutableTreeNode(".epidemic [service data, read-only]"));
            String filter = search.getText().toLowerCase(Locale.ROOT);
            breadcrumb.setText("Content · "+(snapshot==null?0:snapshot.assets().size())+" shown / "+(snapshot==null?0:snapshot.assetState().totalAssets())+" total · max 1000 filtered; Enter to search");
            Map<String,DefaultMutableTreeNode> folders=new LinkedHashMap<>();
            folders.put("",assets);
            for(String path:projectFolders.get())if(path.startsWith("Content/"))contentFolder(folders,path.substring(8));
            if (snapshot != null) {
                var registered=new HashSet<String>();for(var asset:snapshot.assets())if(!asset.trashed())registered.add(asset.path().toLowerCase(Locale.ROOT));
                for(var file:sourceFiles.get())if(file.toString().toLowerCase(Locale.ROOT).contains(filter)&&!registered.contains(java.nio.file.Path.of(snapshot.path()).getParent().relativize(file).toString().replace('\\','/').toLowerCase(Locale.ROOT))){
                    var base=java.nio.file.Path.of(snapshot.path()).getParent();
                    String parent=base.relativize(file.getParent()).toString().replace('\\','/');
                    (parent.equals("Content")?assets:parent.startsWith("Content/")?contentFolder(folders,parent.substring(8)):projectFolder(projectDirs,parent)).add(new DefaultMutableTreeNode(new SourceRow(file)));
                }
                for(Bridge.Document doc:snapshot.documents())if(doc.name().toLowerCase(Locale.ROOT).contains(filter)){
                    int slash=doc.name().lastIndexOf('/');String parent=slash<0?"Documents":"Documents/"+doc.name().substring(0,slash);
                    projectFolder(projectDirs,parent).add(new DefaultMutableTreeNode(new DocRow(doc)));
                }
                for(String folder:snapshot.contentFolders())
                    if(folder.toLowerCase(Locale.ROOT).contains(filter))contentFolder(folders,folder);
                for(Bridge.Asset asset:snapshot.assets().stream().filter(a->a.path().toLowerCase(Locale.ROOT).contains(filter))
                    .sorted(Comparator.comparing(Bridge.Asset::path)).limit(1000).toList()){
                    String path=asset.path().replaceFirst("^Content/","");
                    int slash=path.lastIndexOf('/');
                    var parent=slash<0?assets:contentFolder(folders,path.substring(0,slash));
                    parent.add(new DefaultMutableTreeNode(new AssetRow(asset)));
                }
            }
            // A rename/revision refresh must keep the native selection and the
            // user's expanded folders/scroll, without emitting another edit.
            Set<String> selectedKeys=new HashSet<>();if(tree.getSelectionPaths()!=null)for(var path:tree.getSelectionPaths())selectedKeys.add(treeKey(path));
            Set<String> listKeys=new HashSet<>();for(Object row:list.getSelectedValuesList()){var item=explorerItem(row);if(item!=null)listKeys.add(item.key());}
            Set<String> expanded=new HashSet<>();
            var oldRoot=new TreePath(tree.getModel().getRoot());var paths=tree.getExpandedDescendants(oldRoot);
            if(paths!=null)while(paths.hasMoreElements())expanded.add(treeKey(paths.nextElement()));
            Point scroll=tree.getParent() instanceof JViewport viewport?viewport.getViewPosition():null;
            Point listScroll=list.getParent() instanceof JViewport viewport?viewport.getViewPosition():null;
            boolean wasRefreshing=refreshing;refreshing=true;
            try{
                tree.setModel(new DefaultTreeModel(root){@Override public void valueForPathChanged(TreePath path,Object value){var item=explorerItem(((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject());if(item!=null&&explorerEditable(item))explorerEdit("rename",List.of(item),String.valueOf(value));}});tree.expandRow(0);
                listing.clear();
                for(var rows=root.depthFirstEnumeration();rows.hasMoreElements();){var item=(DefaultMutableTreeNode)rows.nextElement();if(item.getUserObject() instanceof DocRow||item.getUserObject() instanceof AssetRow||item.getUserObject() instanceof SourceRow)listing.addElement(item.getUserObject());}
                if(snapshot!=null)for(var nodes=root.depthFirstEnumeration();nodes.hasMoreElements();){
                    var node=(DefaultMutableTreeNode)nodes.nextElement();TreePath path=new TreePath(node.getPath());
                    if(expanded.contains(treeKey(path))||expanded.isEmpty()&&node==docs)tree.expandPath(path);
                    if(node.getUserObject() instanceof DocRow row&&row.document().id()==snapshot.selection().document() || node.getUserObject() instanceof AssetRow assetRow&&snapshot.selection().kind()==6&&assetRow.asset().id()==snapshot.selection().element()){
                        boolean expand=tree.getExpandsSelectedPaths();tree.setExpandsSelectedPaths(false);
                        try{tree.setSelectionPath(path);}finally{tree.setExpandsSelectedPaths(expand);}
                    }
                }
                var restore=new ArrayList<TreePath>();for(var it=root.depthFirstEnumeration();it.hasMoreElements();){var node=(DefaultMutableTreeNode)it.nextElement();var path=new TreePath(node.getPath());if(selectedKeys.contains(treeKey(path)))restore.add(path);}
                if(!restore.isEmpty())tree.setSelectionPaths(restore.toArray(TreePath[]::new));
                var indices=new ArrayList<Integer>();for(int i=0;i<listing.size();i++){var item=explorerItem(listing.get(i));if(item!=null&&listKeys.contains(item.key()))indices.add(i);}list.setSelectedIndices(indices.stream().mapToInt(Integer::intValue).toArray());
                if(shownFolders.isEmpty()&&!folders.keySet().equals(Set.of("")))tree.expandPath(new TreePath(assets.getPath()));
                if(!shownFolders.isEmpty())
                    folders.forEach((key,node)->{
                        if(!shownFolders.contains(key)&&node.getParent() instanceof DefaultMutableTreeNode parent)
                            tree.expandPath(new TreePath(parent.getPath()));
                    });
                shownFolders.clear();
                if(snapshot!=null)shownFolders.addAll(folders.keySet());
                if(scroll!=null&&tree.getParent() instanceof JViewport viewport)viewport.setViewPosition(scroll);
                if(listScroll!=null&&list.getParent() instanceof JViewport viewport)viewport.setViewPosition(listScroll);
            }finally{refreshing=wasRefreshing;}
        };
        sourceRefreshers.add(rebuild);
        structure(value -> rebuild.run()); search.addActionListener(event -> {assetCommand.accept("Search:"+search.getText(),0L);rebuild.run();});internal.addActionListener(event->rebuild.run());
        final Bridge.Selection[] observedSelection={null};
        observe(value->{
            if(value==null){updateAssetActions.run();return;}
            boolean changed=!Objects.equals(observedSelection[0],value.selection());observedSelection[0]=value.selection();
            if(!changed&&(selectedRow.get() instanceof SourceRow||selectedRow.get() instanceof FolderRow||selectedRow.get() instanceof ProjectFolderRow)){updateAssetActions.run();return;}
            int selectedIndex=-1;
            for(int i=0;i<listing.size();i++){Object row=listing.get(i);if(row instanceof DocRow doc&&doc.document().id()==value.selection().document() || row instanceof AssetRow asset&&value.selection().kind()==6&&asset.asset().id()==value.selection().element()){selectedIndex=i;break;}}
            if(list.getSelectedIndices().length<=1)list.setSelectedIndex(selectedIndex);
            if(tree.getSelectionCount()>1){updateAssetActions.run();return;}
            var root=(DefaultMutableTreeNode)tree.getModel().getRoot();
            for(var nodes=root.depthFirstEnumeration();nodes.hasMoreElements();){
                var node=(DefaultMutableTreeNode)nodes.nextElement();
                if(node.getUserObject() instanceof DocRow row&&row.document().id()==value.selection().document() || node.getUserObject() instanceof AssetRow assetRow&&value.selection().kind()==6&&assetRow.asset().id()==value.selection().element()){
                    boolean expand=tree.getExpandsSelectedPaths();tree.setExpandsSelectedPaths(false);
                    tree.setSelectionPath(new TreePath(node.getPath()));tree.setExpandsSelectedPaths(expand);updateAssetActions.run();return;
                }
            }
            tree.clearSelection();
            updateAssetActions.run();
        });
        tree.addTreeSelectionListener(event->{
            if(refreshing)return;Object chosen=tree.getLastSelectedPathComponent();
            if(chosen instanceof DefaultMutableTreeNode node&&node.getUserObject() instanceof DocRow row)
                select.accept(new Bridge.Selection(0,row.document().id(),0));
            else if(chosen instanceof DefaultMutableTreeNode node&&node.getUserObject() instanceof AssetRow row)select.accept(new Bridge.Selection(6,0,row.asset().id()));
            else if(chosen==tree.getModel().getRoot())select.accept(new Bridge.Selection(0,0,0));
        });
        Supplier<List<ExplorerItem>> selectedItems=()->{
            if(mode.getSelectedItem().equals("Tree")){var paths=tree.getSelectionPaths();return paths==null?List.of():Arrays.stream(paths).map(path->explorerItem(((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject())).filter(Objects::nonNull).toList();}
            return list.getSelectedValuesList().stream().map(this::explorerItem).filter(Objects::nonNull).toList();
        };
        installExplorerKeys(tree,selectedItems,()->explorerDirectory(selectedRow.get()));
        installExplorerKeys(list,selectedItems,()->explorerDirectory(selectedRow.get()));
        installExplorerMouse(tree,list,listing,selectedItems);
        if(!GraphicsEnvironment.isHeadless()){
            installExplorerTransfer(tree,selectedItems);installExplorerTransfer(list,selectedItems);
        }
        return panel;
    }
    private static DefaultMutableTreeNode projectFolder(Map<String,DefaultMutableTreeNode> folders,String path){
        if(folders.containsKey(path))return folders.get(path);
        int slash=path.lastIndexOf('/');var parent=projectFolder(folders,slash<0?"":path.substring(0,slash));
        var node=new DefaultMutableTreeNode(new ProjectFolderRow(path));parent.add(node);folders.put(path,node);return node;
    }
    private record SourceRow(java.nio.file.Path path){public String toString(){return path.getFileName().toString();}}
    private record FolderRow(String path){
        @Override public String toString(){return path.isEmpty()?"Content":path.substring(path.lastIndexOf('/')+1);}
    }
    private static DefaultMutableTreeNode contentFolder(Map<String,DefaultMutableTreeNode> folders,String path){
        String prefix="";
        var parent=folders.get("");
        for(String part:path.split("/")){
            prefix=prefix.isEmpty()?part:prefix+"/"+part;
            String key=prefix.toLowerCase(Locale.ROOT);
            var folder=folders.get(key);
            if(folder==null){
                folder=new DefaultMutableTreeNode(new FolderRow(prefix));
                folders.put(key,folder);
                parent.add(folder);
            }
            parent=folder;
        }
        return parent;
    }
    private record AssetRow(Bridge.Asset asset){@Override public String toString(){return asset.path().substring(asset.path().lastIndexOf('/')+1)+(asset.trashed()?" · Trash":!asset.present()?" · Missing":"");}}
    private record DocRow(Bridge.Document document) { @Override public String toString() { String type=switch(document.kind()){case 0->"Scene";case 1->"Prefab";case 2->"Graph";case 3->"UI Document";case 4->"UI Flow";default->"Document";};return document.name().equals(type)?type:document.name()+" · "+type; } }
    private String nodeLabel(Bridge.Node row){
        if(row.kind()==3&&snapshot!=null)for(var graph:snapshot.graphs())if(graph.document()==row.document())
            for(var node:graph.nodes())if(node.id()==row.id()){
                String type=graph.catalogue().stream().filter(r->r.type()==node.type()).map(Bridge.GraphTemplate::name).findFirst().orElse("Graph");
                return node.name().equals(type)?type:node.name()+" · "+type;
            }
        if(row.kind()==2&&row.label().equals("Prefab entity "+unsigned(row.id())))
            return row.parent()==0&&snapshot!=null?snapshot.documents().stream().filter(d->d.id()==row.document()).map(Bridge.Document::name).findFirst().orElse("Entity"):"Entity";
        if(row.kind()==1){String prefix="Entity "+unsigned(row.id());if(row.label().startsWith(prefix))return "Entity"+row.label().substring(prefix.length());}
        return row.kind()==3?"Graph":row.label();
    }
    private static String treeKey(TreePath path){
        StringBuilder key=new StringBuilder();Object[] parts=path.getPath();
        for(int i=1;i<parts.length;i++){
            Object value=((DefaultMutableTreeNode)parts[i]).getUserObject();
            key.append('/').append(value instanceof DocRow row?Long.toUnsignedString(row.document().id()):value);
        }
        return key.toString();
    }
    private JComponent hierarchy() {
        JTree tree = new JTree();
        installSceneKeys(tree,()->snapshot==null?0:snapshot.selection().document(),()->snapshot==null?0:snapshot.selection().kind()==1?snapshot.selection().element():0);
        Map<Bridge.Selection,DefaultMutableTreeNode> selections=new HashMap<>();
        structure(value -> {
            DefaultMutableTreeNode root = new DefaultMutableTreeNode("World / Scene / Prefab");
            selections.clear();
            if (value != null) {
                Map<Long,DefaultMutableTreeNode> documents = new HashMap<>();
                for (Bridge.Document doc : value.documents()) {
                    DefaultMutableTreeNode node = new DefaultMutableTreeNode(new DocRow(doc)); root.add(node); documents.put(doc.id(), node);
                    selections.put(new Bridge.Selection(0,doc.id(),0),node);
                }
                Map<String,DefaultMutableTreeNode> nodes = new HashMap<>();
                Map<DefaultMutableTreeNode,DefaultMutableTreeNode> componentGroups=new HashMap<>();
                for (Bridge.Node row : value.nodes()) {
                    var node=new DefaultMutableTreeNode(row);
                    nodes.put(nodeKey(row),node);
                    selections.put(row.selection(),node);
                }
                for (Bridge.Node row : value.nodes()) {
                    DefaultMutableTreeNode parent = nodes.get(row.document() + ":" + row.parent()+":"+(row.kind()==5||row.kind()==7?2:row.kind())+":0:0");
                    if (parent == null) parent = documents.get(row.document());
                    if(parent!=null&&row.kind()==5) {
                        var group=componentGroups.get(parent);
                        if(group==null){group=new DefaultMutableTreeNode("Components");parent.add(group);componentGroups.put(parent,group);}
                        parent=group;
                    }
                    if (parent != null) parent.add(nodes.get(nodeKey(row)));
                }
            }
            Set<String> expanded=new HashSet<>();var previous=tree.getExpandedDescendants(new TreePath(tree.getModel().getRoot()));
            if(previous!=null)while(previous.hasMoreElements())expanded.add(treeKey(previous.nextElement()));
            Point scroll=tree.getParent() instanceof JViewport viewport?viewport.getViewPosition():null;
            tree.setModel(new DefaultTreeModel(root));tree.expandRow(0);
            for(var enumeration=root.depthFirstEnumeration();enumeration.hasMoreElements();){
                var node=(DefaultMutableTreeNode)enumeration.nextElement();var path=new TreePath(node.getPath());
                if(expanded.contains(treeKey(path)))tree.expandPath(path);
            }
            if(scroll!=null&&tree.getParent() instanceof JViewport viewport)viewport.setViewPosition(scroll);
        });
        observe(value->{
            var node=value==null?null:selections.get(value.selection());
            var path=node==null?null:new TreePath(node.getPath());
            if(!(tree.getSelectionCount()>1&&tree.isPathSelected(path))&&!Objects.equals(tree.getSelectionPath(),path)){
                tree.setExpandsSelectedPaths(false);
                tree.setSelectionPath(path);
                tree.setExpandsSelectedPaths(true);
            }
        });
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree owner, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean focus) {
                Component result = super.getTreeCellRendererComponent(owner, value, selected, expanded, leaf, row, focus);
                if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof Bridge.Node data) setText(nodeLabel(data));
                return result;
            }
        });
        tree.addTreeSelectionListener(event -> {
            if (refreshing) return;
            Object value = tree.getLastSelectedPathComponent();
            if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof Bridge.Node row)
                select.accept(row.selection());
            else if(value instanceof DefaultMutableTreeNode node&&node.getUserObject() instanceof DocRow doc)select.accept(new Bridge.Selection(0,doc.document().id(),0));
            else if(value==tree.getModel().getRoot())select.accept(new Bridge.Selection(0,0,0));
        });
        tree.addMouseListener(new MouseAdapter(){
            @Override public void mousePressed(MouseEvent event){popup(event);}
            @Override public void mouseReleased(MouseEvent event){popup(event);}
            private void popup(MouseEvent event){
                if(!event.isPopupTrigger()||!canEditHierarchy())return;
                var path=tree.getPathForLocation(event.getX(),event.getY());
                var target=hierarchyTarget(path);
                if(target==null&&path!=null&&path.getLastPathComponent() instanceof DefaultMutableTreeNode node&&
                    node.getUserObject() instanceof Bridge.Node row&&(row.kind()==2||row.kind()==7)){
                    var menu=new JPopupMenu();
                    var base=snapshot;
                    long token=generation;
                    if(row.kind()==2&&row.parent()!=0)menuItem(menu,"Reparent Prefab Child…",()->{
                        var parents=base.nodes().stream().filter(parent->parent.kind()==2&&parent.document()==row.document()&&parent.id()!=row.id()).toList();
                        int chosen=choose(tree,"Logical Prefab Parent",parents.stream().map(Bridge.Node::label).toList());
                        if(chosen>=0)hierarchyCommand.accept(new HierarchyEdit(token,base.revision(),"prefab-parent",
                            row.document(),row.id(),unsigned(parents.get(chosen).id())));
                    });
                    if(row.kind()==2)menuItem(menu,"Link Nested Prefab…",()->{
                        var prefabs=base.documents().stream().filter(doc->doc.kind()==1&&doc.id()!=row.document()).toList();
                        if(prefabs.isEmpty())return;
                        int chosen=choose(tree,"Link Nested Prefab",prefabs.stream().map(Bridge.Document::name).toList());
                        if(chosen>=0)hierarchyCommand.accept(new HierarchyEdit(token,base.revision(),"link-prefab",
                            row.document(),row.id(),unsigned(prefabs.get(chosen).id())));
                    });
                    if(row.kind()==7){
                        menuItem(menu,"Open Linked Definition",()->base.documents().stream().filter(doc->doc.id()==row.prefab())
                            .findFirst().ifPresent(openDocument));
                        menuItem(menu,"Remove Prefab Link",()->hierarchyCommand.accept(new HierarchyEdit(token,base.revision(),
                            "unlink-prefab",row.document(),row.id(),null)));
                    }
                    menu.show(tree,event.getX(),event.getY());
                    return;
                }
                if(target==null)return;
                var menu=new JPopupMenu();
                long document=target.document(),node=target.element();
                long token=generation,revision=snapshot.revision();
                BiConsumer<String,String> edit=(action,argument)->hierarchyCommand.accept(new HierarchyEdit(token,revision,action,document,node,argument));
                menuItem(menu,node==0?"New Entity":"Create Child",()->edit.accept("create",null));
                if(node!=0){
                    menuItem(menu,"Rename",()->{
                        String name=JOptionPane.showInputDialog(tree,"Entity name");
                        if(name!=null&&!name.isBlank())edit.accept("rename",name);
                    });
                    menuItem(menu,"Delete Subtree",()->{
                        if(JOptionPane.showConfirmDialog(tree,"Delete this entity and its children?","Delete Subtree",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
                            edit.accept("delete",null);
                    });
                    menuItem(menu,"Reparent…",()->{
                        var parents=snapshot.nodes().stream().filter(row->row.kind()==1&&row.document()==document&&row.id()!=node).toList();
                        if(parents.isEmpty())return;
                        var choice=choose(tree,"Reparent (keep local transform)",parents.stream().map(row->row.label()+" ["+unsigned(row.id())+"]").toList());
                        if(choice>=0)edit.accept("parent",unsigned(parents.get(choice).id()));
                    });
                    menuItem(menu,"Unparent",()->edit.accept("parent","0"));
                    menuItem(menu,"Assign Prefab…",()->{
                        var prefabs=snapshot.documents().stream().filter(doc->doc.kind()==1).toList();
                        if(prefabs.isEmpty())return;
                        var choice=choose(tree,"Assign Prefab",prefabs.stream().map(doc->doc.name()+" ["+unsigned(doc.id())+"]").toList());
                        if(choice>=0)edit.accept("prefab",unsigned(prefabs.get(choice).id()));
                    });
                }
                menu.show(tree,event.getX(),event.getY());
            }
        });
        if(!GraphicsEnvironment.isHeadless()){
            tree.setDragEnabled(true);
            tree.setDropMode(DropMode.ON_OR_INSERT);
            final boolean[] referenceSource={false};
            final Runnable clearReference=()->tree.setToolTipText(null);
            tree.addMouseListener(new MouseAdapter(){@Override public void mousePressed(MouseEvent e){referenceSource[0]=e.isAltDown();}});
            tree.addHierarchyListener(e->{if(!tree.isShowing()&&referenceDrag!=null)referenceDrag.cancelFor(tree);});
            tree.setTransferHandler(new TransferHandler(){
                private final DataFlavor flavor=localFlavor(HierarchyEdit.class,"Scene hierarchy");
                @Override public int getSourceActions(JComponent component){return referenceSource[0]?COPY:MOVE;}
                @Override protected Transferable createTransferable(JComponent component){
                    var source=referenceSource[0]?UiPanels.this.referenceTarget(tree.getSelectionPath()):hierarchyTarget(tree.getSelectionPath());
                    if(!canEditHierarchy()||source==null||source.element()==0)return null;
                    if(referenceSource[0]&&referenceDrag!=null)return referenceDrag.sceneTransfer(tree,source.document(),source.element());
                    var move=new HierarchyEdit(generation,snapshot.revision(),"parent",source.document(),source.element(),null);
                    return new Transferable(){
                        public DataFlavor[] getTransferDataFlavors(){return new DataFlavor[]{flavor};}
                        public boolean isDataFlavorSupported(DataFlavor type){return flavor.equals(type);}
                        public Object getTransferData(DataFlavor type)throws UnsupportedFlavorException{
                            if(!isDataFlavorSupported(type))throw new UnsupportedFlavorException(type);
                            return move;
                        }
                    };
                }
                private HierarchyEdit drop(TransferSupport support){
                    if(!support.isDrop()||!canEditHierarchy()||!support.isDataFlavorSupported(flavor))return null;
                    var location=(JTree.DropLocation)support.getDropLocation();
                    var target=hierarchyTarget(location.getPath());
                    try{
                        var edit=(HierarchyEdit)support.getTransferable().getTransferData(flavor);
                        if(target==null||target.document()!=edit.document()||target.element()==edit.node()
                            ||generation!=edit.generation()||snapshot.revision()!=edit.revision())return null;
                        int index=location.getChildIndex();
                        if(index<0)
                            return new HierarchyEdit(edit.generation(),edit.revision(),"parent",edit.document(),edit.node(),unsigned(target.element()));
                        var parent=(DefaultMutableTreeNode)location.getPath().getLastPathComponent();
                        long before=0;
                        if(index<parent.getChildCount()){
                            var child=(DefaultMutableTreeNode)parent.getChildAt(index);
                            if(!(child.getUserObject() instanceof Bridge.Node row)||row.kind()!=1)return null;
                            before=row.id();
                        }
                        if(before==edit.node())return null;
                        return new HierarchyEdit(edit.generation(),edit.revision(),"order",edit.document(),edit.node(),unsigned(target.element())+":"+unsigned(before));
                    }catch(UnsupportedFlavorException|java.io.IOException error){return null;}
                }
                private Bridge.Selection referenceTarget(TransferSupport support){return support.isDrop()?UiPanels.this.referenceTarget(((JTree.DropLocation)support.getDropLocation()).getPath()):null;}
                @Override public boolean canImport(TransferSupport support){
                    if(referenceDrag!=null&&referenceDrag.fromGraph(support.getTransferable())) {
                        var target=referenceTarget(support);if(target==null)return false;
                        support.setDropAction(COPY);
                        return referenceDrag.hoverScene(support.getTransferable(),target.document(),target.element(),(valid,reason)->tree.setToolTipText(reason),clearReference);
                    }
                    return drop(support)!=null;
                }
                @Override public boolean importData(TransferSupport support){
                    if(referenceDrag!=null&&referenceDrag.fromGraph(support.getTransferable())) {
                        var target=referenceTarget(support);if(target==null)return false;
                        referenceDrag.dropScene(support.getTransferable(),target.document(),target.element(),tree);return true;
                    }
                    var edit=drop(support);if(edit==null)return false;hierarchyCommand.accept(edit);return true;
                }
                @Override protected void exportDone(JComponent source,Transferable data,int action){if(referenceDrag!=null&&data!=null)referenceDrag.sourceDone(data);}
            });
        }
        return new JScrollPane(tree);
    }
    private boolean canEditHierarchy(){return interactive&&snapshot!=null&&!snapshot.playing()&&hierarchyAvailable.getAsBoolean();}
    private boolean canEditSystems(){return interactive&&snapshot!=null&&!snapshot.playing()&&systemsAvailable.getAsBoolean();}
    private JComponent systems(){
        var panel=new JPanel(new BorderLayout(4,4));
        var world=new JCheckBox("World scope");
        var rows=new DefaultListModel<Bridge.SystemItem>();
        var list=new JList<>(rows);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> owner,Object value,int index,boolean selected,boolean focused){
                super.getListCellRendererComponent(owner,value,index,selected,focused);
                if(value instanceof Bridge.SystemItem system&&snapshot!=null){
                    String graph=snapshot.documents().stream().filter(doc->doc.id()==system.graph()).map(Bridge.Document::name)
                        .findFirst().orElse("Missing Graph");
                    setText((system.enabled()?"Enabled":"Disabled")+" · "+graph+" ["+unsigned(system.graph())+"]");
                }
                return this;
            }
        });
        var controls=new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton add=new JButton("Add System…"),edit=new JButton("Change Graph…");
        JButton toggle=new JButton("Enable / Disable"),remove=new JButton("Remove");
        for(var button:List.of(add,edit,toggle,remove))controls.add(button);
        panel.add(world,BorderLayout.NORTH);panel.add(new JScrollPane(list));panel.add(controls,BorderLayout.SOUTH);
        LongSupplier scope=()->world.isSelected()||snapshot==null?0:
            snapshot.documents().stream().filter(doc->doc.kind()==0&&doc.id()==snapshot.selection().document())
                .mapToLong(Bridge.Document::id).findFirst().orElse(snapshot.entry());
        Runnable availability=()->{
            boolean graph=canEditSystems()&&snapshot.documents().stream().anyMatch(doc->doc.kind()==2);
            add.setEnabled(graph);
            edit.setEnabled(graph&&list.getSelectedValue()!=null);
            toggle.setEnabled(canEditSystems()&&list.getSelectedValue()!=null);
            remove.setEnabled(toggle.isEnabled());
        };
        Runnable refresh=()->{
            var desired=snapshot==null?List.<Bridge.SystemItem>of():snapshot.systems().stream().filter(row->row.scene()==scope.getAsLong()).toList();
            if(!Collections.list(rows.elements()).equals(desired)){
                long selected=list.getSelectedValue()==null?0:list.getSelectedValue().id();
                rows.clear();desired.forEach(rows::addElement);
                for(int i=0;i<rows.size();i++)if(rows.get(i).id()==selected)list.setSelectedIndex(i);
            }
            list.repaint();availability.run();
        };
        observe(value->refresh.run());authoringControls.add(availability);
        world.addActionListener(e->refresh.run());
        list.addListSelectionListener(e->availability.run());
        BiConsumer<String,Long> chooseGraph=(action,target)->{
            var base=snapshot;
            long token=generation;
            var graphs=base.documents().stream().filter(doc->doc.kind()==2).toList();
            int chosen=choose(panel,action.equals("add")?"Add Graph System":"Change System Graph",
                graphs.stream().map(doc->doc.name()+" ["+unsigned(doc.id())+"]").toList());
            if(chosen>=0)gestureCommand.apply(new GestureEdit(token,base.revision(),34,List.of(action,unsigned(target),unsigned(graphs.get(chosen).id()))));
        };
        add.addActionListener(e->{if(add.isEnabled())chooseGraph.accept("add",scope.getAsLong());});
        edit.addActionListener(e->{if(edit.isEnabled())chooseGraph.accept("graph",list.getSelectedValue().id());});
        toggle.addActionListener(e->{
            if(!toggle.isEnabled())return;
            var system=list.getSelectedValue();
            gestureCommand.apply(new GestureEdit(generation,snapshot.revision(),34,List.of("enable",unsigned(system.id()),system.enabled()?"0":"1")));
        });
        remove.addActionListener(e->{
            if(remove.isEnabled())gestureCommand.apply(new GestureEdit(generation,snapshot.revision(),34,List.of("remove",unsigned(list.getSelectedValue().id()))));
        });
        return panel;
    }
    private record ResourceDrag(long generation,long project,long revision,long id,boolean prefab) {}
    private static final DataFlavor RESOURCE_FLAVOR=localFlavor(ResourceDrag.class,"Project resource");
    private static DataFlavor localFlavor(Class<?> type,String label){
        try{
            return new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType+";class="+type.getName(),label,type.getClassLoader());
        }catch(ClassNotFoundException error){throw new ExceptionInInitializerError(error);}
    }
    public static Bridge.Asset uiResource(Transferable transfer,Bridge.Reply reply)throws Exception{
        if(reply==null||reply.snapshot()==null||!transfer.isDataFlavorSupported(RESOURCE_FLAVOR))return null;
        var resource=(ResourceDrag)transfer.getTransferData(RESOURCE_FLAVOR);var snapshot=reply.snapshot();
        if(resource.prefab()||resource.generation()!=reply.generation()||resource.project()!=snapshot.project()||resource.revision()!=snapshot.revision())throw new IllegalStateException("ui.stale_resource_drop");
        return snapshot.assets().stream().filter(a->a.id()==resource.id()&&!a.trashed()).findFirst().orElse(null);
    }
    private boolean canPlaceResource(){return interactive&&snapshot!=null&&!snapshot.playing()&&sceneResourcesAvailable.getAsBoolean();}
    static boolean texture(Bridge.Asset asset){
        String path=asset.path().toLowerCase(Locale.ROOT);
        return !asset.trashed()&&!asset.cookedKey().isEmpty()&&(path.endsWith(".png")||path.endsWith(".webp"));
    }
    private void installSceneDrop(String panel,NativeViewport viewport){
        final Runnable clearReference=()->{viewport.referenceHover(0);viewport.setCursor(Cursor.getDefaultCursor());};
        new DropTarget(viewport,DnDConstants.ACTION_COPY,new DropTargetAdapter(){
            private void hover(DropTargetDragEvent e){
                if(referenceDrag==null||!referenceDrag.fromGraph(e.getTransferable())){e.acceptDrag(DnDConstants.ACTION_COPY);return;}
                long picked=viewport.pick(e.getLocation().x,e.getLocation().y);
                boolean valid=referenceDrag.hoverScene(e.getTransferable(),sceneDocument(panel,snapshot),picked,(ok,reason)->{viewport.referenceHover(ok?picked:0);viewport.setCursor(Cursor.getPredefinedCursor(ok?Cursor.CROSSHAIR_CURSOR:Cursor.DEFAULT_CURSOR));},clearReference);
                if(valid)e.acceptDrag(DnDConstants.ACTION_COPY);else e.rejectDrag();
            }
            @Override public void dragEnter(DropTargetDragEvent e){hover(e);}
            @Override public void dragOver(DropTargetDragEvent e){hover(e);}
            @Override public void dragExit(DropTargetEvent e){viewport.referenceHover(0);viewport.setCursor(Cursor.getDefaultCursor());}
            @Override public void drop(DropTargetDropEvent event){
                if(referenceDrag!=null&&referenceDrag.fromGraph(event.getTransferable())) {
                    long picked=viewport.pick(event.getLocation().x,event.getLocation().y);
                    if(picked==0){event.rejectDrop();referenceDrag.cancel();return;}
                    event.acceptDrop(DnDConstants.ACTION_COPY);referenceDrag.dropScene(event.getTransferable(),sceneDocument(panel,snapshot),picked,viewport);event.dropComplete(true);return;
                }
                if(!canPlaceResource()||!event.isDataFlavorSupported(RESOURCE_FLAVOR)){event.rejectDrop();return;}
                try {
                    event.acceptDrop(DnDConstants.ACTION_COPY);
                    var data=(ResourceDrag)event.getTransferable().getTransferData(RESOURCE_FLAVOR);
                    var base=snapshot;
                    if(data.generation()!=generation||data.project()!=base.project()||data.revision()!=base.revision()){
                        event.dropComplete(false);return;
                    }
                    long scene=sceneDocument(panel,base);
                    Point cursor=event.getLocation();
                    if(data.prefab()){
                        double[] point=viewport.pointer(cursor.x,cursor.y);
                        if(point.length!=10){event.dropComplete(false);return;}
                        gestureCommand.apply(new GestureEdit(generation,base.revision(),33,List.of("place",unsigned(scene),
                            unsigned(data.id()),Double.toString(point[8]),Double.toString(point[9]))));
                    }else{
                        long picked=viewport.pick(cursor.x,cursor.y);
                        if(base.nodes().stream().noneMatch(node->node.document()==scene&&node.id()==picked&&node.prefab()!=0)){
                            if(picked!=0){event.dropComplete(false);return;}
                            double[] point=viewport.pointer(cursor.x,cursor.y);
                            var prefabs=base.assetState().references().stream()
                                .filter(ref->ref.source()==data.id()&&ref.origin().equals("prefab.sprite"))
                                .map(ref->base.documents().stream().filter(doc->doc.kind()==1&&doc.id()==ref.dependent()).findFirst())
                                .flatMap(Optional::stream).distinct().toList();
                            if(point.length!=10||prefabs.isEmpty()){event.dropComplete(false);return;}
                            SwingUtilities.invokeLater(()->{
                                if(!canPlaceResource()||generation!=data.generation())return;
                                int choice=choose(viewport,"Place Prefab Using This Sprite",prefabs.stream().map(Bridge.Document::name).toList());
                                if(choice>=0)gestureCommand.apply(new GestureEdit(data.generation(),base.revision(),33,
                                    List.of("place",unsigned(scene),unsigned(prefabs.get(choice).id()),Double.toString(point[8]),Double.toString(point[9]))));
                            });
                        }else{
                            SwingUtilities.invokeLater(()->assignSprite(viewport,base,data.generation(),scene,picked,data.id()));
                        }
                    }
                    event.dropComplete(true);
                }catch(UnsupportedFlavorException|java.io.IOException error){event.dropComplete(false);}
            }
        });
    }
    private void assignSprite(Component parent,Bridge.Snapshot base,long token,long document,long node,long texture){
        if(!canPlaceResource()||generation!=token)return;
        if(node!=0&&JOptionPane.showConfirmDialog(parent,"Assign to the Prefab definition? All its instances will use this sprite.",
            "Assign Sprite",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        gestureCommand.apply(new GestureEdit(token,base.revision(),33,List.of("sprite",unsigned(base.assetRevision()),
            unsigned(document),unsigned(node),unsigned(texture))));
    }
    private static long selectedPrefab(Bridge.Snapshot snapshot){
        var selection=snapshot.selection();
        if(selection.kind()==7)return 0;
        if(selection.kind()==1)return snapshot.nodes().stream().filter(node->node.kind()==1&&node.document()==selection.document()&&node.id()==selection.element())
            .mapToLong(Bridge.Node::prefab).findFirst().orElse(0);
        return snapshot.documents().stream().anyMatch(doc->doc.kind()==1&&doc.id()==selection.document())?selection.document():0;
    }
    private JPanel resourceActions(){
        var panel=Theme.actionRows();
        var sprite=new JButton("Choose Sprite…");
        var definition=new JButton("Open Prefab Definition");
        var removeSprite=new JButton("Remove Sprite");
        var fitSprite=new JButton("Fit Sprite to Prefab");
        var resetSprite=new JButton("Reset Sprite Size");
        fitSprite.setToolTipText("Preserve aspect ratio and shrink into the Prefab unit bounds");
        resetSprite.setToolTipText("Restore the original 64 pixels per world unit");
        for(var button:List.of(removeSprite,fitSprite,resetSprite))panel.add(button);
        for(var entry:Map.of(removeSprite,"sprite",fitSprite,"sprite-fit",resetSprite,"sprite-reset").entrySet())entry.getKey().addActionListener(e->{
            if(!canPlaceResource()||snapshot==null)return;
            var base=snapshot;
            gestureCommand.apply(new GestureEdit(generation,base.revision(),33,List.of(entry.getValue(),unsigned(base.assetRevision()),
                unsigned(base.selection().document()),unsigned(base.selection().kind()==1?base.selection().element():0),"0")));
        });
        var binding=new JLabel();
        panel.add(sprite);panel.add(definition);panel.add(binding);
        Runnable update=()->{
            long prefab=snapshot==null?0:selectedPrefab(snapshot);
            panel.setVisible(prefab!=0);
            sprite.setEnabled(prefab!=0&&canPlaceResource()&&snapshot.storage()==2&&snapshot.assets().stream().anyMatch(UiPanels::texture));
            definition.setVisible(prefab!=0&&snapshot.selection().kind()==1);
            boolean bound=prefab!=0&&snapshot.assetState().references().stream().anyMatch(ref->ref.dependent()==prefab&&ref.origin().equals("prefab.sprite"));
            for(var button:List.of(removeSprite,fitSprite,resetSprite))button.setEnabled(bound&&canPlaceResource()&&snapshot.storage()==2);
            binding.setText(prefab==0?"":snapshot.assetState().references().stream()
                .filter(ref->ref.dependent()==prefab&&ref.origin().equals("prefab.sprite")).findFirst()
                .map(ref->snapshot.assets().stream().filter(asset->asset.id()==ref.source()).findFirst()
                    .map(asset->(asset.trashed()||!asset.present()?"Missing: ":"Sprite: ")+asset.path()+" ["+unsigned(asset.id())+"]")
                    .orElse("Sprite ID "+unsigned(ref.source()))).orElse("No sprite"));
        };
        observe(value->update.run());authoringControls.add(update);
        definition.addActionListener(e->{
            if(snapshot==null)return;
            long prefab=selectedPrefab(snapshot);
            snapshot.documents().stream().filter(doc->doc.id()==prefab).findFirst().ifPresent(openDocument);
            snapshot.nodes().stream().filter(node->node.kind()==2&&node.parent()==0&&node.document()==prefab).findFirst()
                .ifPresent(node->select.accept(node.selection()));
        });
        sprite.addActionListener(e->{
            if(!canPlaceResource())return;
            var base=snapshot;
            long token=generation;
            var textures=base.assets().stream().filter(UiPanels::texture).toList();
            int chosen=choose(panel,"Choose Imported Sprite",textures.stream().map(asset->asset.path()+" ["+unsigned(asset.id())+"]").toList());
            if(chosen>=0)assignSprite(panel,base,token,base.selection().document(),base.selection().kind()==1?base.selection().element():0,textures.get(chosen).id());
        });
        return panel;
    }
    private boolean canEditComponent(){return interactive&&snapshot!=null&&!snapshot.playing()&&componentAvailable.getAsBoolean();}
    static String componentLabel(String name){
        String prefix="editor.example.";
        int at=name.indexOf(prefix);
        if(at<0||at+prefix.length()>=name.length())return name;
        int start=at+prefix.length();
        return name.substring(0,at)+Character.toUpperCase(name.charAt(start))+name.substring(start+1);
    }
    private List<Bridge.ComponentType> availableComponents(Bridge.Snapshot value){
        var selected=value.selection();
        return value.componentTypes().stream().filter(type->value.nodes().stream().noneMatch(node->
            node.kind()==5&&node.document()==selected.document()&&node.id()==selected.element()&&
                node.component()==type.id()&&node.part()==0)).toList();
    }
    private JPanel componentActions(){
        JPanel toolbar=Theme.actionRows();
        JButton add=new JButton("Add Component"),remove=new JButton("Remove Component"),graph=new JButton("Attach Graph…");
        add.setToolTipText("Add a registered component to this Prefab entity. Placements inherit it.");
        remove.setToolTipText("Remove this component from the Prefab definition.");
        JButton child=new JButton("Create Prefab Child"),deleteChild=new JButton("Delete Prefab Child");
        for(var button:List.of(add,remove,graph,child,deleteChild))toolbar.add(button);
        Runnable update=()->{
            int kind=snapshot==null?0:snapshot.selection().kind();
            toolbar.setVisible(kind==2||kind==5);
            add.setEnabled(canEditComponent()&&kind==2&&!availableComponents(snapshot).isEmpty());
            remove.setEnabled(canEditComponent()&&(kind==5||(kind==2&&snapshot.nodes().stream().anyMatch(n->n.kind()==5&&n.document()==snapshot.selection().document()&&n.parent()==snapshot.selection().element()))));
            graph.setEnabled(canEditComponent()&&(kind==2||kind==5)&&snapshot.documents().stream().anyMatch(doc->doc.kind()==2));
            child.setEnabled(canEditComponent()&&kind==2);
            deleteChild.setEnabled(canEditComponent()&&kind==2&&snapshot.nodes().stream().anyMatch(node->
                node.kind()==2&&node.parent()!=0&&node.selection().equals(snapshot.selection())));
        };
        observe(value->update.run());
        authoringControls.add(update);
        add.addActionListener(e->{
            if(!canEditComponent()||snapshot.selection().kind()!=2)return;
            var base=snapshot;
            long token=generation;
            var types=availableComponents(base);
            int chosen=choose(toolbar,"Add Component",types.stream().map(type->componentLabel(type.name())).toList());
            if(chosen>=0)componentCommand.accept(new ComponentEdit(token,base.revision(),base.selectionRevision(),"add",unsigned(types.get(chosen).id())));
        });
        remove.addActionListener(e->{
            if(!canEditComponent())return;
            var base=snapshot;long token=generation;
            String target=null;
            if(base.selection().kind()==2){
                var components=base.nodes().stream().filter(n->n.kind()==5&&n.document()==base.selection().document()&&n.parent()==base.selection().element()).toList();
                int choice=choose(toolbar,"Remove Component",components.stream().map(Bridge.Node::label).toList());
                if(choice<0)return;var selected=components.get(choice).selection();target=unsigned(selected.component())+" "+unsigned(selected.part());
            }else if(base.selection().kind()!=5)return;
            if(JOptionPane.showConfirmDialog(toolbar,"Remove this component from its Prefab definition?","Remove Component",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
                componentCommand.accept(new ComponentEdit(token,base.revision(),base.selectionRevision(),"remove",target));
        });
        graph.addActionListener(e->{
            if(!canEditComponent())return;
            var base=snapshot;
            long token=generation;
            var graphs=base.documents().stream().filter(doc->doc.kind()==2).toList();
            int chosen=choose(toolbar,"Attach Graph",graphs.stream().map(Bridge.Document::name).toList());
            if(chosen>=0)componentCommand.accept(new ComponentEdit(token,base.revision(),base.selectionRevision(),"graph",unsigned(graphs.get(chosen).id())));
        });
        child.addActionListener(e->{
            if(child.isEnabled())componentCommand.accept(new ComponentEdit(generation,snapshot.revision(),snapshot.selectionRevision(),"child",null));
        });
        deleteChild.addActionListener(e->{
            if(!deleteChild.isEnabled())return;
            var edit=new ComponentEdit(generation,snapshot.revision(),snapshot.selectionRevision(),"delete-child",null);
            if(JOptionPane.showConfirmDialog(toolbar,"Delete the selected Prefab subtree?","Delete Prefab Child",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
                componentCommand.accept(edit);
        });
        return toolbar;
    }
    private static Bridge.Selection hierarchyTarget(TreePath path){
        if(path==null||!(path.getLastPathComponent() instanceof DefaultMutableTreeNode node))return null;
        if(node.getUserObject() instanceof Bridge.Node row&&row.kind()==1)return row.selection();
        if(node.getUserObject() instanceof DocRow row&&row.document().kind()==0)return new Bridge.Selection(0,row.document().id(),0);
        return null;
    }
    private Bridge.Selection referenceTarget(TreePath path){
        if(path==null||!(path.getLastPathComponent() instanceof DefaultMutableTreeNode node))return null;
        if(node.getUserObject() instanceof Bridge.Node row&&(row.kind()==1||row.kind()==2))return row.selection();
        if(node.getUserObject() instanceof DocRow row&&row.document().kind()==1&&snapshot!=null)
            return snapshot.nodes().stream().filter(n->n.document()==row.document().id()&&n.kind()==2&&n.parent()==0).map(Bridge.Node::selection).findFirst().orElse(null);
        return null;
    }
    public record ExplorerItem(String kind,long id,String path){public String key(){return kind+":"+Long.toUnsignedString(id)+":"+path;}}
    public record ExplorerEdit(long generation,long project,String action,List<ExplorerItem> items,String target){public ExplorerEdit{items=List.copyOf(items);}}
    private Function<ExplorerEdit,java.util.concurrent.CompletableFuture<Bridge.Reply>> explorerCommand=edit->java.util.concurrent.CompletableFuture.completedFuture(null);
    public void explorerCommands(Function<ExplorerEdit,java.util.concurrent.CompletableFuture<Bridge.Reply>> command){explorerCommand=command;}
    private ExplorerItem explorerItem(Object row){
        if(row instanceof DocRow doc)return new ExplorerItem("document",doc.document().id(),"Documents/"+doc.document().name());
        if(row instanceof AssetRow asset)return new ExplorerItem("asset",asset.asset().id(),asset.asset().path());
        if(row instanceof SourceRow source&&snapshot!=null)return new ExplorerItem(source.path().startsWith(java.nio.file.Path.of(snapshot.path()).getParent().resolve("Scripts"))&&source.path().toString().toLowerCase(Locale.ROOT).endsWith(".cs")?"source":"file",0,java.nio.file.Path.of(snapshot.path()).getParent().relativize(source.path()).toString().replace('\\','/'));
        if(row instanceof FolderRow folder)return new ExplorerItem("folder",0,folder.path().isEmpty()?"Content":"Content/"+folder.path());
        if(row instanceof ProjectFolderRow folder)return new ExplorerItem("folder",0,folder.path());
        return null;
    }
    private String explorerDirectory(Object row){var item=explorerItem(row);if(item==null)return "";if(item.kind().equals("folder"))return item.path();int slash=item.path().lastIndexOf('/');return slash<0?"":item.path().substring(0,slash);}
    private boolean explorerWritable(){return interactive&&snapshot!=null&&snapshot.storage()==2&&!snapshot.playing();}
    private static boolean explorerEditable(ExplorerItem item){return !item.kind().equals("file")&&(!item.kind().equals("folder")||item.path().contains("/"));}
    private boolean explorerAllowed(String action,List<ExplorerItem> items){return snapshot!=null&&items.stream().allMatch(item->explorerEditable(item)&&(!action.equals("delete")||!item.kind().equals("document")||item.id()!=snapshot.entry())&&(!item.kind().equals("asset")||snapshot.assets().stream().anyMatch(asset->asset.id()==item.id()&&!asset.trashed())));}
    private void explorerEdit(String action,List<ExplorerItem> items,String target){if(explorerWritable())explorerCommand.apply(new ExplorerEdit(generation,snapshot.project(),action,items,target)).exceptionally(error->{SwingUtilities.invokeLater(()->history(error.getMessage(),2));return null;});}
    private void installExplorerKeys(JComponent component,Supplier<List<ExplorerItem>> selected,Supplier<String> folder){
        for(String[] binding:new String[][]{{"control C","copy"},{"control X","cut"},{"control V","paste"},{"control D","duplicate"},{"DELETE","delete"},{"F2","rename"}}){
            String action="explorer."+binding[1];component.getInputMap().put(KeyStroke.getKeyStroke(binding[0]),action);
            component.getActionMap().put(action,new AbstractAction(){public void actionPerformed(ActionEvent event){var items=selected.get();if(!binding[1].equals("paste")&&!explorerAllowed(binding[1],items))return;if(binding[1].equals("rename")&&component instanceof JTree tree&&items.size()==1&&explorerEditable(items.getFirst())){tree.startEditingAtPath(tree.getSelectionPath());return;}if(binding[1].equals("paste")||!items.isEmpty())explorerEdit(binding[1],items,folder.get());}});
        }
    }
    private JPopupMenu explorerMenu(List<ExplorerItem> items,String folder){
        JPopupMenu menu=new JPopupMenu();
        if(items.size()==1){var item=items.getFirst();if(item.kind().equals("document"))menuItem(menu,"Open",()->snapshot.documents().stream().filter(d->d.id()==item.id()).findFirst().ifPresent(openDocument));
            if(item.kind().equals("source")){menuItem(menu,"Open C#",()->openSource.accept(java.nio.file.Path.of(snapshot.path()).getParent().resolve(item.path()),false));menuItem(menu,"Open With…",()->openSource.accept(java.nio.file.Path.of(snapshot.path()).getParent().resolve(item.path()),true));}
        }
        boolean directory=items.isEmpty()||items.size()==1&&items.getFirst().kind().equals("folder");
        if(directory){
            if(folder.isEmpty()||folder.equals("Documents")||folder.startsWith("Documents/")){
                var create=new JMenu("New Document");create.setEnabled(documentCommandsEnabled);for(int kind=0;kind<5;kind++){final int type=kind;var item=new JMenuItem(new String[]{"Scene","Prefab","Graph","UI Document","UI Flow"}[kind]);item.addActionListener(e->explorerEdit("new:"+type,List.of(),folder));create.add(item);}menu.add(create);
            }
            if(folder.isEmpty()||folder.equals("Scripts")||folder.startsWith("Scripts/"))menuItem(menu,"New C# Class…",()->explorerEdit("new-source",List.of(),folder));
            menuItem(menu,"New Folder…",()->explorerEdit("new-folder",List.of(),folder));
            if(folder.equals("Content")||folder.startsWith("Content/"))menuItem(menu,"Import Here…",()->explorerEdit("import",List.of(),folder));
            menuItem(menu,"Paste",()->explorerEdit("paste",items,folder));
        }
        var editable=items.stream().filter(UiPanels::explorerEditable).toList();
        if(!editable.isEmpty()){
            menu.addSeparator();for(String action:List.of("copy","cut","duplicate","delete")){menuItem(menu,action.substring(0,1).toUpperCase()+action.substring(1),()->explorerEdit(action,editable,folder));menu.getComponent(menu.getComponentCount()-1).setEnabled(explorerAllowed(action,editable));}
            if(editable.size()==1){menuItem(menu,"Rename…",()->explorerEdit("rename",editable,""));menu.getComponent(menu.getComponentCount()-1).setEnabled(explorerAllowed("rename",editable));menuItem(menu,"Move…",()->explorerEdit("move",editable,""));menu.getComponent(menu.getComponentCount()-1).setEnabled(explorerAllowed("move",editable));}
        }
        if(items.size()==1&&items.getFirst().kind().equals("asset")){var item=items.getFirst();for(String action:List.of("Reimport","Restore","Assign to Prefab")){menuItem(menu,action,()->assetCommand.accept(action,item.id()));var asset=snapshot.assets().stream().filter(a->a.id()==item.id()).findFirst().orElse(null);menu.getComponent(menu.getComponentCount()-1).setEnabled(asset!=null&&(action.equals("Restore")?asset.trashed():!asset.trashed()&&(!action.equals("Assign to Prefab")||texture(asset))));}}
        menu.setEnabled(explorerWritable());for(var child:menu.getComponents())child.setEnabled(child.isEnabled()&&explorerWritable());return menu;
    }
    private void installExplorerMouse(JTree tree,JList<Object> list,DefaultListModel<Object> listing,Supplier<List<ExplorerItem>> selected){
        final javax.swing.Timer[] rename={null};final Object[] pressed={null};final boolean[] already={false};final long[] selectionChanged={0};
        tree.addTreeSelectionListener(e->{if(!refreshing)selectionChanged[0]=System.nanoTime();});list.addListSelectionListener(e->{if(!refreshing)selectionChanged[0]=System.nanoTime();});
        var mouse=new MouseAdapter(){
            private void popup(MouseEvent event){
                if(!event.isPopupTrigger()||!explorerWritable())return;if(rename[0]!=null)rename[0].stop();
                Object row=null;
                if(event.getComponent()==tree){var path=tree.getPathForLocation(event.getX(),event.getY());if(path==null)tree.clearSelection();else{if(!tree.isPathSelected(path))tree.setSelectionPath(path);row=((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject();}}
                else{int index=list.locationToIndex(event.getPoint());if(index>=0&&list.getCellBounds(index,index).contains(event.getPoint())){if(!list.isSelectedIndex(index))list.setSelectedIndex(index);row=listing.get(index);}else list.clearSelection();}
                explorerMenu(selected.get(),explorerDirectory(row)).show(event.getComponent(),event.getX(),event.getY());
            }
            @Override public void mousePressed(MouseEvent event){
                if(rename[0]!=null)rename[0].stop();popup(event);already[0]=false;pressed[0]=null;
                if(!SwingUtilities.isLeftMouseButton(event)||event.isControlDown()||event.isShiftDown())return;
                if(event.getComponent()==tree){var path=tree.getPathForLocation(event.getX(),event.getY());if(path!=null){already[0]=tree.isPathSelected(path)&&tree.getSelectionCount()==1&&System.nanoTime()-selectionChanged[0]>500_000_000L;pressed[0]=((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject();}}
                else{int i=list.locationToIndex(event.getPoint());if(i>=0&&list.getCellBounds(i,i).contains(event.getPoint())){already[0]=list.isSelectedIndex(i)&&list.getSelectedIndices().length==1&&System.nanoTime()-selectionChanged[0]>500_000_000L;pressed[0]=listing.get(i);}}
            }
            @Override public void mouseReleased(MouseEvent event){popup(event);}
            @Override public void mouseClicked(MouseEvent event){
                if(!SwingUtilities.isLeftMouseButton(event)||event.isControlDown()||event.isShiftDown())return;
                var item=explorerItem(pressed[0]);if(item==null)return;
                if(event.getClickCount()==2){if(rename[0]!=null)rename[0].stop();if(pressed[0] instanceof DocRow doc)openDocument.accept(doc.document());else if(pressed[0] instanceof SourceRow source)openSource.accept(source.path(),false);return;}
                if(already[0]&&explorerEditable(item)){
                    rename[0]=new javax.swing.Timer(550,e->{if(selected.get().size()==1&&selected.get().getFirst().key().equals(item.key())){if(event.getComponent()==tree)tree.startEditingAtPath(tree.getSelectionPath());else explorerEdit("rename",List.of(item),"");}});rename[0].setRepeats(false);rename[0].start();
                }
            }
        };tree.addMouseListener(mouse);list.addMouseListener(mouse);
    }
    private record ExplorerTransfer(long generation,long project,List<ExplorerItem> items){}
    private static final DataFlavor EXPLORER_FLAVOR=localFlavor(ExplorerTransfer.class,"Project Explorer files");
    private void installExplorerTransfer(JComponent component,Supplier<List<ExplorerItem>> selected){
        if(component instanceof JTree tree){tree.setDragEnabled(true);tree.setDropMode(DropMode.ON);}else if(component instanceof JList<?> list){list.setDragEnabled(true);list.setDropMode(DropMode.ON);}
        component.setTransferHandler(new TransferHandler(){
            public int getSourceActions(JComponent source){return COPY_OR_MOVE;}
            protected Transferable createTransferable(JComponent source){
                if(!explorerWritable())return null;var items=selected.get().stream().filter(UiPanels::explorerEditable).toList();if(items.isEmpty())return null;
                var data=new ExplorerTransfer(generation,snapshot.project(),items);ResourceDrag resource=null;
                if(items.size()==1){var item=items.getFirst();if(item.kind().equals("document")&&snapshot.documents().stream().anyMatch(d->d.id()==item.id()&&d.kind()==1))resource=new ResourceDrag(generation,snapshot.project(),snapshot.revision(),item.id(),true);
                    else if(item.kind().equals("asset")&&snapshot.assets().stream().anyMatch(a->a.id()==item.id()&&(texture(a)||a.path().toLowerCase(Locale.ROOT).endsWith(".ttf")||a.path().toLowerCase(Locale.ROOT).endsWith(".otf"))))resource=new ResourceDrag(generation,snapshot.project(),snapshot.revision(),item.id(),false);}
                final ResourceDrag placed=resource;
                return new Transferable(){public DataFlavor[] getTransferDataFlavors(){return placed==null?new DataFlavor[]{EXPLORER_FLAVOR}:new DataFlavor[]{EXPLORER_FLAVOR,RESOURCE_FLAVOR};}public boolean isDataFlavorSupported(DataFlavor f){return f.equals(EXPLORER_FLAVOR)||placed!=null&&f.equals(RESOURCE_FLAVOR);}public Object getTransferData(DataFlavor f)throws UnsupportedFlavorException{if(f.equals(EXPLORER_FLAVOR))return data;if(placed!=null&&f.equals(RESOURCE_FLAVOR))return placed;throw new UnsupportedFlavorException(f);}};
            }
            private String destination(TransferSupport support){Object row=null;if(component instanceof JTree tree){var path=((JTree.DropLocation)support.getDropLocation()).getPath();if(path!=null)row=((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject();}else{int i=((JList.DropLocation)support.getDropLocation()).getIndex();if(i>=0&&i<((JList<?>)component).getModel().getSize())row=((JList<?>)component).getModel().getElementAt(i);}var item=explorerItem(row);return item!=null&&item.kind().equals("folder")?item.path():null;}
            public boolean canImport(TransferSupport support){if(!explorerWritable()||!support.isDrop()||!support.isDataFlavorSupported(EXPLORER_FLAVOR))return false;String folder=destination(support);if(folder==null)return false;try{var data=(ExplorerTransfer)support.getTransferable().getTransferData(EXPLORER_FLAVOR);if(data.generation()!=generation||data.project()!=snapshot.project())return false;for(var item:data.items()){String mount=item.kind().equals("document")?"Documents":item.kind().equals("asset")?"Content":item.kind().equals("source")?"Scripts":item.path().startsWith("Content/")?"Content":item.path().startsWith("Documents/")?"Documents":item.path().startsWith("Scripts/")?"Scripts":"";if(!mount.isEmpty()&&!folder.equals(mount)&&!folder.startsWith(mount+"/")||item.kind().equals("folder")&&(folder.equals(item.path())||folder.startsWith(item.path()+"/")))return false;}}catch(Exception error){return false;}support.setDropAction(MOVE);return true;}
            public boolean importData(TransferSupport support){if(!canImport(support))return false;try{var data=(ExplorerTransfer)support.getTransferable().getTransferData(EXPLORER_FLAVOR);if(data.generation()!=generation||data.project()!=snapshot.project())return false;explorerEdit("drop",data.items(),destination(support));return true;}catch(Exception error){history(error.getMessage(),2);return false;}}
        });
    }
    private void installSceneKeys(Component component,LongSupplier document,LongSupplier node){
        var handler=new KeyAdapter(){public void keyPressed(KeyEvent event){
            String action=event.isControlDown()?switch(event.getKeyCode()){case KeyEvent.VK_C->"copy";case KeyEvent.VK_X->"cut";case KeyEvent.VK_V->"paste";default->null;}:event.getKeyCode()==KeyEvent.VK_DELETE?"delete-many":null;
            if(action==null||!canEditHierarchy()||snapshot==null)return;long doc=document.getAsLong(),id=node.getAsLong();if(doc==0||snapshot.documents().stream().noneMatch(d->d.id()==doc&&d.kind()==0)||id==0&&!action.equals("paste"))return;
            var ids=new ArrayList<String>();if(component instanceof JTree tree&&tree.getSelectionPaths()!=null)for(var path:tree.getSelectionPaths()){var target=hierarchyTarget(path);if(target!=null&&target.document()==doc&&target.element()!=0)ids.add(unsigned(target.element()));}if(ids.isEmpty()&&id!=0)ids.add(unsigned(id));
            var args=new ArrayList<String>(List.of(action,unsigned(doc),action.equals("paste")?"0":unsigned(id)));if(!action.equals("paste"))args.add(String.join(" ",ids));
            gestureCommand.apply(new GestureEdit(generation,snapshot.revision(),29,args));event.consume();
        }};component.addKeyListener(handler);
    }

    private static String unsigned(long id){return Long.toUnsignedString(id);}
    private static void menuItem(JPopupMenu menu,String label,Runnable action){
        var item=new JMenuItem(label);item.addActionListener(e->action.run());menu.add(item);
    }
    private static int choose(Component parent,String title,List<String> labels){
        var picker=new JComboBox<>(labels.toArray(String[]::new));picker.setRenderer(new DefaultListCellRenderer(){{putClientProperty("html.disable",true);}});
        return JOptionPane.showConfirmDialog(parent,picker,title,JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION?picker.getSelectedIndex():-1;
    }
    private static String nodeKey(Bridge.Node row){return row.document()+":"+row.id()+":"+row.kind()+":"+row.component()+":"+row.part();}
}
