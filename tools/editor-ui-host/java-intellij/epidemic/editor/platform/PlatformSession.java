package epidemic.editor.platform;

import epidemic.editor.*;
import epidemic.u1.NativeViewport;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.fileChooser.*;
import com.intellij.openapi.project.*;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.*;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.content.*;
import com.intellij.ide.ui.LafManager;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** One native workspace per IDE container. IntelliJ is the only window/docking owner. */
public final class PlatformSession implements Disposable {
    public record DocumentView(UiPanels reader,JComponent component,VirtualFile file,JLabel title){}
    public final Catalog catalog=new Catalog();
    private final Project project;
    private final FeatureRegistry features=new FeatureRegistry();
    private final Map<String,VirtualFile> documents=new LinkedHashMap<>();
    private final List<DocumentView> views=new ArrayList<>();
    private final Map<DocumentView,GraphEditor> graphViews=new IdentityHashMap<>();
    private final Map<DocumentView,epidemic.editor.GameUiDesigner> uiViews=new IdentityHashMap<>();
    private final Map<String,Content> contents=new HashMap<>();
    private final Map<String,ToolWindow> groups=new LinkedHashMap<>();
    private final Map<String,String> targets=new HashMap<>();
    private final Map<String,Content> selectedContextTabs=new HashMap<>();
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Epidemic preferences");t.setDaemon(true);return t;});
    private final Path output=Path.of(System.getProperty("epidemic.ui.output"));
    private final Path profile=Path.of(System.getProperty("epidemic.ui.profile"));
    private final RecentProjects recent=new RecentProjects(profile);
    private final boolean smoke=Boolean.getBoolean("epidemic.ui.platform.smoke");
    private final long started=System.nanoTime();
    private ScriptWorkspace scripts;
    private Bridge bridge;
    private Bridge.Snapshot snapshot;
    private Bridge.Service service=Bridge.Service.Unavailable;
    private UiPanels tools;
    private JFrame launcher;
    private JLabel launcherStatus;
    private DefaultListModel<RecentProjects.Entry> recentRows;
    private boolean disposed,opened,closing;
    private boolean expectedDisconnect,recoveringSmoke;
    private long recoveryProject;
    private int recoveryViews;
    private Set<DocumentView> recoveryReaders=Set.of();
    private Rectangle recoveryBounds;
    private String context="",selectedPanel="scene.editor";
    private DocumentView activeDocumentView;
    private DefaultActionGroup menu;
    private AnAction saveAction,saveAllAction,undoAction,redoAction,playAction,stopAction,playToggleAction;
    private javax.swing.Timer assetPoll;
    private boolean assetPolling;
    private long loggedContentRevision;
    private String importFolder="",assetQuery="";
    private record PickerImport(Bridge participant,long generation,List<VirtualFile> files,String folder) {}
    private PickerImport pickerImport;
    private Bridge.Selection pendingSelection;
    private Bridge.Selection reconnectSelection;
    private boolean selecting;
    private boolean rejectedCommand;
    private final Set<VirtualFile> pendingDocumentCloses=new HashSet<>();
    private final Deque<Runnable> readyActions=new ArrayDeque<>();
    private record FloatingGuard(List<WindowListener> originals,WindowListener guard){}
    private Integer smokeWindowChoice;
    private int smokeClosePrompts;
    private CompletableFuture<Bridge.Reply> activeSave;
    private final Map<Window,FloatingGuard> floatingGuards=new HashMap<>();
    private FeatureRegistry.Feature lifecycleFeature,playFeature;
    private ToolWindow navigation,primary,secondary,bottom;
    private final VetoableProjectManagerListener closeGuard=new VetoableProjectManagerListener(){
        public boolean canClose(Project candidate){
            if(candidate!=project||!opened)return true;
            edt(()->close(true));return false;
        }
    };
    private final epidemic.editor.GraphSceneDragCoordinator referenceDrag;
    public PlatformSession(Project project){this.project=project;
        referenceDrag=new epidemic.editor.GraphSceneDragCoordinator(()->bridge==null?null:bridge.latest(),this::graphCommand,value->{var bar=WindowManager.getInstance().getStatusBar(project);if(bar!=null)bar.setInfo(value);});
        scripts=new ScriptWorkspace(project,()->snapshot==null?null:Path.of(snapshot.path()).getParent(),(schema,root)->{
            if(!ready()||snapshot.playing()||!Path.of(snapshot.path()).getParent().equals(root))return CompletableFuture.failedFuture(new IOException("script.session_changed_or_playing"));
            Bridge participant=bridge;long projectId=snapshot.project();
            var flushes=new ArrayList<CompletableFuture<Void>>();if(tools!=null)flushes.add(tools.flushDrafts());for(var view:views)flushes.add(view.reader().flushDrafts());
            return CompletableFuture.allOf(flushes.toArray(CompletableFuture[]::new)).thenCompose(ignored->{
                var current=participant.latest();
                if(bridge!=participant||current==null||current.snapshot()==null||current.snapshot().project()!=projectId||current.snapshot().playing())return CompletableFuture.failedFuture(new IOException("script.session_changed_or_playing"));
                return participant.callAt(current.generation(),current.snapshot().revision(),39,schema);
            });
        },this::reportProblem,()->snapshot);
        scripts.filesChanged(()->{if(tools!=null)tools.refreshSources();for(var view:views)view.reader().refreshSources();});
    }
    public boolean isDisposed(){return disposed;}
    public void activateWindow(){edt(()->{
        Window target=opened?WindowManager.getInstance().getFrame(project):launcher;
        if(target==null)return;
        if(target instanceof Frame frame)frame.setExtendedState(frame.getExtendedState()&~Frame.ICONIFIED);
        target.setVisible(true);target.toFront();target.requestFocus();
        if(target instanceof JFrame frame){frame.getRootPane().revalidate();frame.getRootPane().repaint();}

    });}
    private void edt(Runnable action){ApplicationManager.getApplication().invokeLater(()->{if(!disposed&&!project.isDisposed())try{action.run();}catch(Throwable error){failure(error);}});}
    private void record(String message){
        System.out.println(message);
        try{Files.createDirectories(output);Files.writeString(output.resolve("platform-status.log"),message+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
        catch(IOException error){throw new UncheckedIOException(error);}
    }
    public void start(){
        record("INFO host="+(Boolean.getBoolean("epidemic.ui.standalone")?"Epidemic standalone product":"IntelliJ development plugin")+" owner="+ToolWindowManager.getInstance(project).getClass().getName()+" provider=epidemic.platform.panel; Platform owns all docking");
        if(Boolean.getBoolean("epidemic.ui.standalone")){
            // The game product has its own menu/document commands. IDE project
            // and run-configuration widgets would expose an unrelated workflow.
            var settings=com.intellij.ide.ui.UISettings.getInstance();
            settings.setShowMainToolbar(true);
            settings.setShowNewMainToolbar(true);
            settings.setMainMenuDisplayMode(com.intellij.ide.ui.MainMenuDisplayMode.MERGED_WITH_MAIN_TOOLBAR);
            settings.setShowNavigationBar(false);
            settings.fireUISettingsChanged();
        }
        var laf=LafManager.getInstance();
        var themes=laf.getInstalledThemes().iterator();
        while(themes.hasNext()){
            var theme=themes.next();
            if(theme.getName().toLowerCase(Locale.ROOT).contains("islands dark")){
                laf.setCurrentUIThemeLookAndFeel(theme);laf.updateUI();break;
            }
        }
        record("INFO JetBrains lookAndFeel="+laf.getCurrentUIThemeLookAndFeel().getName());
        ProjectManager.getInstance().addProjectManagerListener(closeGuard);
        JPopupMenu.setDefaultLightWeightPopupEnabled(false);ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);
        com.intellij.openapi.util.registry.Registry.get("ide.allow.split.and.reorder.in.tool.window").setValue(true);
        JFrame frame=WindowManager.getInstance().getFrame(project);if(frame!=null){
            if(Boolean.getBoolean("epidemic.ui.standalone"))frame.getRootPane().putClientProperty(com.intellij.openapi.wm.impl.content.ToolWindowContentUi.HIDE_ID_LABEL,"true");
            frame.setVisible(false);
        }
        project.getMessageBus().connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER,new FileEditorManagerListener(){
            @Override public void selectionChanged(FileEditorManagerEvent event){
                VirtualFile file=event.getNewFile();String id=file==null?null:file.getUserData(PanelEditorProvider.PANEL);
                if(file!=null&&file.getUserData(ScriptWorkspace.OWNER)!=null){selectedPanel="code.space";context("Code");}
                if(id!=null&&event.getNewEditor() instanceof PanelEditorProvider.Editor editor){
                    activateDocumentView(editor.view);
                }
            }
        });
        var focusManager=KeyboardFocusManager.getCurrentKeyboardFocusManager();
        java.beans.PropertyChangeListener editorFocus=event->{if(event.getNewValue() instanceof Component component)edt(()->views.stream().filter(view->SwingUtilities.isDescendingFrom(component,view.component())).findFirst().ifPresent(this::activateDocumentView));};
        focusManager.addPropertyChangeListener("focusOwner",editorFocus);
        com.intellij.openapi.util.Disposer.register(this,()->focusManager.removePropertyChangeListener("focusOwner",editorFocus));
        launcher();
        require(bridge==null&&tools==null,"Launcher created native workspace early");
        record("PASS Platform Launcher first; no native workspace/viewport before project choice");
        if(smoke)later(400,()->connect(3,output.resolve("platform-game-"+System.nanoTime()).toString(),"JetBrains UI smoke"));
    }
    private void launcher(){
        if(launcher!=null){launcher.setVisible(true);refreshRecent();return;}
        launcher=new JFrame("Epidemic Engine");launcher.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        launcher.addWindowListener(new WindowAdapter(){@Override public void windowClosing(WindowEvent event){exit();}});
        JPanel root=Theme.island(new BorderLayout(16,16));root.setBorder(BorderFactory.createEmptyBorder(28,28,28,28));
        JLabel heading=new JLabel("Epidemic Engine");heading.setFont(heading.getFont().deriveFont(Font.BOLD,26));
        JPanel title=new JPanel(new BorderLayout(8,8));title.add(heading);title.add(new JLabel("Create or open a project"),BorderLayout.SOUTH);root.add(title,BorderLayout.NORTH);
        JPanel actions=new JPanel(new GridLayout(0,1,8,8));
        actions.add(new JButton(new AbstractAction("Create Project…"){@Override public void actionPerformed(ActionEvent event){newProject();}}));
        actions.add(new JButton(new AbstractAction("Open Project…"){@Override public void actionPerformed(ActionEvent event){openPicker();}}));
        actions.add(new JButton(new AbstractAction("Settings / UI Gallery"){@Override public void actionPerformed(ActionEvent event){JOptionPane.showMessageDialog(launcher,InspectorForms.gallery(catalog,features),"Editor Preferences",JOptionPane.PLAIN_MESSAGE);}}));
        actions.add(new JButton(new AbstractAction("Exit"){@Override public void actionPerformed(ActionEvent event){exit();}}));root.add(actions,BorderLayout.WEST);
        recentRows=new DefaultListModel<>();JList<RecentProjects.Entry> list=new JList<>(recentRows);
        list.setCellRenderer((owner,value,index,selected,focus)->{JLabel row=new JLabel(value.title()+"  ·  "+value.path());row.setOpaque(true);row.setBackground(selected?Theme.TAB:Theme.TOOL);row.setForeground(Theme.TEXT);row.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));return row;});
        JPanel recents=new JPanel(new BorderLayout(8,8));recents.add(new JLabel("Recent Projects — last 10 successful opens"),BorderLayout.NORTH);recents.add(new JScrollPane(list));
        JPanel buttons=new JPanel();JButton open=new JButton("Open"),remove=new JButton("Remove from List");buttons.add(open);buttons.add(remove);recents.add(buttons,BorderLayout.SOUTH);
        open.addActionListener(event->{var entry=list.getSelectedValue();if(entry!=null)connect(2,entry.path());});
        list.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)&&e.getClickCount()==2&&list.locationToIndex(e.getPoint())>=0)open.doClick();}});
        remove.addActionListener(event->{var entry=list.getSelectedValue();if(entry!=null)CompletableFuture.runAsync(()->{try{recent.remove(entry);}catch(IOException error){throw new UncheckedIOException(error);}},io).whenComplete((v,e)->edt(()->{if(e!=null)failure(e);refreshRecent();}));});
        root.add(recents);launcherStatus=new JLabel("Choose or create a game project");root.add(launcherStatus,BorderLayout.SOUTH);
        launcher.setContentPane(root);launcher.setSize(1050,540);launcher.setLocationRelativeTo(null);launcher.setVisible(true);refreshRecent();
    }
    private void refreshRecent(){CompletableFuture.supplyAsync(()->{try{return recent.load();}catch(IOException e){throw new UncheckedIOException(e);}},io).whenComplete((entries,error)->edt(()->{if(error!=null){failure(error);return;}recentRows.clear();entries.forEach(recentRows::addElement);}));}
    private void newProject(){
        JTextField name=new JTextField("MyGame"),parent=new JTextField(System.getProperty("user.home"));
        JPanel form=new JPanel(new GridLayout(0,1,6,6));form.add(new JLabel("Project name"));form.add(name);form.add(new JLabel("Parent directory"));form.add(parent);
        form.add(new JComboBox<>(new String[]{"Empty Scene — current native schema"}));
        if(JOptionPane.showConfirmDialog(launcher,form,"Create Project",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        String value=name.getText();
        if(!ProjectNames.valid(value)){failure(new IOException("Invalid Windows project name"));return;}
        connect(3,Path.of(parent.getText()).resolve(value).toString(),value);
    }
    private void openPicker(){
        FileChooserDescriptor descriptor=new FileChooserDescriptor(true,false,false,false,false,false)
            .withTitle("Open Project.epidemicproj or legacy .epidemic");
        FileChooser.chooseFile(descriptor,project,launcher,null,file->connect(2,file.getPath()));
    }
    private void connect(int operation,String...args){
        if(service==Bridge.Service.Loading||opened)return;
        service=Bridge.Service.Loading;
        if(bridge==null){bridge=new Bridge(Path.of(System.getProperty("epidemic.ui.backend")),output,this::state,this::edt);bridge.connect().thenCompose(reply->bridge.call(operation,args)).whenComplete((reply,error)->edt(()->{if(error!=null)failure(error);else workspace(reply.snapshot());}));}
        else bridge.call(operation,args).whenComplete((reply,error)->edt(()->{if(error!=null)failure(error);else workspace(reply.snapshot());}));
    }
    private String loggedGraphDiagnostic="";
    private String loggedUiDiagnostic="";
    private void state(Bridge.State state){
        service=state.service();
        boolean rejected=service==Bridge.Service.Ready&&!state.diagnostic().isEmpty();
        if(service==Bridge.Service.Ready)rejectedCommand=rejected;
        if(rejected){
            pendingSelection=null;
            if(tools!=null){
                if(state.diagnostic().startsWith("Import rejected:"))reportProblem(state.diagnostic());
                else tools.problem(state.diagnostic());
            }
        }
        if(state.reply()!=null&&state.reply().snapshot()!=null){snapshot=state.reply().snapshot();if(tools!=null){tools.refresh(snapshot,rejected);tools.runtime(state.reply().runtime());tools.gameUi(state.reply().ui());}for(var view:List.copyOf(views)){view.reader().refresh(snapshot,rejected);view.reader().runtime(state.reply().runtime());view.reader().gameUi(state.reply().ui());var ui=uiViews.get(view);if(ui!=null)ui.refresh(state.reply());refreshDocument(view);}refreshDocumentCommands();
            JFrame frame=WindowManager.getInstance().getFrame(project);if(frame!=null)frame.setTitle("Epidemic — "+snapshot.title()+" · "+snapshot.path()+(snapshot.dirty()?" · Unsaved":"")+(service==Bridge.Service.Loading?" · Working…":service==Bridge.Service.Error?" · Disconnected — read-only":""));
        }
        if(snapshot!=null&&tools!=null&&state.reply()!=null){String signature=String.join("\n",state.reply().ui().problems());if(!signature.equals(loggedUiDiagnostic)){loggedUiDiagnostic=signature;for(var message:state.reply().ui().problems())tools.problem(message);}}
        if(snapshot!=null&&tools!=null&&state.reply()!=null&&state.service()==Bridge.Service.Ready){String diagnostic="";for(var graph:snapshot.graphs())if(!graph.report().isEmpty()&&!graph.report().startsWith("OK")){diagnostic=state.reply().generation()+":"+snapshot.revision()+":"+graph.document()+":"+graph.report();if(!diagnostic.equals(loggedGraphDiagnostic))tools.problem((graph.report().contains("native_preview_requires_play")?"Warning: ":"")+"Graph [graph="+Long.toUnsignedString(graph.document())+"] "+graph.report());break;}loggedGraphDiagnostic=diagnostic;}
        if(snapshot!=null && tools!=null && snapshot.assetState().revision()!=loggedContentRevision){
            var events=snapshot.assetState().events();int count=(int)Math.min(events.size(),Math.max(0,snapshot.assetState().revision()-loggedContentRevision));
            for(var event:events.subList(events.size()-count,events.size())){
                if(event.kind()==2||event.kind()==3)reportProblem(event.diagnostic());
                else tools.log(event.diagnostic());
            }
            loggedContentRevision=snapshot.assetState().revision();
        }
        if(state.service()==Bridge.Service.Ready){startAssetPolling();startRuntimePolling();if(snapshot!=null&&snapshot.selection().kind()==6&&!context.equals("Asset"))context("Asset");else if(snapshot!=null&&snapshot.selection().kind()!=6&&context.equals("Asset"))context(Catalog.context(selectedPanel));flushSelection();}
        if(state.service()==Bridge.Service.Ready&&!readyActions.isEmpty()){var next=readyActions.removeFirst();edt(next);}
        if(state.service()==Bridge.Service.Error||state.service()==Bridge.Service.Unavailable)referenceDrag.cancel();
        if(state.service()==Bridge.Service.Error){if(expectedDisconnect)record("INFO Expected smoke disconnect; immutable snapshot/layout retained");else failure(new IOException(state.diagnostic()));}
    }
    private UiPanels reader(){UiPanels result=new UiPanels(catalog,features,this::openDocument,this::select,this::importPicker,this::cancelImports,this::newDocument,this::renameDocument,this::editField);result.assetCommands(this::assetAction);result.documentCommands(this::documentAction);result.contentFolderCommands(this::newContentFolder);result.projectFolderCommands(scripts::projectFolders,scripts::createFolder);result.folderActions(this::folderAction);result.explorerCommands(this::explorerEdit);result.referenceDrag(referenceDrag);result.sourceFileActions(scripts::fileAction);result.runtimeCommands(this::runtimeCommand);result.runtimeBuild(scripts::buildActive);result.runtimeNavigation(this::runtimeNavigate);
        result.assetPreview((id,key,divisor)->{
            Bridge participant=bridge;
            var current=participant==null?null:participant.latest();
            if(current==null||!current.capabilities().contains("asset-preview"))
                return CompletableFuture.failedFuture(new IOException("ui.preview_unavailable"));
            return participant.assetPreview(current.generation(),id,key,divisor);
        });result.hierarchyCommands(()->supports("scene-hierarchy"),this::hierarchyEdit);result.componentCommands(()->supports("component-authoring"),this::componentEdit);result.sceneGestures(()->supports("scene-gestures"),this::sceneGesture);result.sceneResources(()->supports("scene-resources"));result.systemsCommands(()->supports("scene-systems"));result.graphCommands(()->supports("graph-authoring"),this::sceneGesture);result.gameUiCommands(args->{var current=bridge.latest();return graphCommand(current.generation(),current.snapshot().revision(),44,args);},this::uiTool);result.sourceCommands(scripts::sourceFiles,(path,with)->scripts.open(path,1,with),scripts::newClass);result.sourceNavigator(template->scripts.open(Path.of(snapshot.path()).getParent().resolve(template.source()),template.line(),false));if(bridge!=null&&bridge.latest()!=null)result.runtime(bridge.latest().runtime());return result;}
    private void runtimeNavigate(epidemic.editor.RuntimeLogView.Link link){
        if(snapshot==null)return;
        if(!link.source().isEmpty()){
            Path root=Path.of(snapshot.path()).getParent().toAbsolutePath().normalize();Path source=root.resolve(link.source()).normalize();
            if(source.startsWith(root.resolve("Scripts"))&&source.toString().endsWith(".cs"))scripts.open(source,Math.max(1,link.line()),false);return;
        }
        long document=link.graph()!=0?link.graph():link.scene();
        if(link.asset()!=0){select(new Bridge.Selection(6,0,link.asset()));return;}
        if(document==0)return;
        select(new Bridge.Selection(link.graph()!=0?(link.node()!=0?3:0):1,document,link.graph()!=0?link.node():link.entity()));
        snapshot.documents().stream().filter(d->d.id()==document).findFirst().ifPresent(this::openDocument);
    }
    private CompletableFuture<Bridge.Reply> sceneGesture(UiPanels.GestureEdit edit){
        if(edit.operation()==38&&!edit.arguments().isEmpty()&&edit.arguments().getFirst().equals("run")&&!allowScriptExecution())return CompletableFuture.failedFuture(new IOException("script.execution_cancelled"));
        if(!supports(switch(edit.operation()){case 33->"scene-resources";case 34->"scene-systems";case 38->"graph-authoring";default->"scene-gestures";})||snapshot.playing())
            return CompletableFuture.failedFuture(new IOException("ui.readonly_or_busy"));
        var future=bridge.callAt(edit.generation(),edit.revision(),edit.operation(),edit.arguments().toArray(String[]::new));
        if(!Set.of("move","cancel").contains(edit.arguments().getFirst()))
            future.whenComplete((reply,error)->{if(error!=null)edt(()->{if(edit.operation()==38)reportProblem(error.getMessage());else documentFailure(error);});});
        return future;
    }
    private void componentEdit(UiPanels.ComponentEdit edit){
        if(!supports("component-authoring")||snapshot.playing())return;
        String selection=Long.toUnsignedString(edit.selectionRevision());
        String[] args=edit.argument()==null?new String[]{selection,edit.action()}:new String[]{selection,edit.action(),edit.argument()};
        bridge.callAt(edit.generation(),edit.revision(),30,args)
            .whenComplete((reply,error)->{if(error!=null)edt(()->documentFailure(error));});
    }
    private void hierarchyEdit(UiPanels.HierarchyEdit edit){
        if(!supports("scene-hierarchy")||snapshot.playing())return;
        var args=new ArrayList<String>();
        args.add(edit.action());
        args.add(Long.toUnsignedString(edit.document()));
        args.add(Long.toUnsignedString(edit.node()));
        if(edit.argument()!=null)args.add(edit.argument());
        bridge.callAt(edit.generation(),edit.revision(),29,args.toArray(String[]::new))
            .whenComplete((reply,error)->{if(error!=null)edt(()->documentFailure(error));});
    }
    private CompletableFuture<Bridge.Reply> editField(ScalarInspector.Edit edit){
        if(!supports("scalar-inspector")||snapshot.playing()||!pendingDocumentCloses.isEmpty())return CompletableFuture.failedFuture(new IOException("ui.readonly_or_busy"));
        service=Bridge.Service.Loading;refreshDocumentCommands();
        return bridge.callAt(edit.generation(),edit.revision(),16,Long.toUnsignedString(edit.selectionRevision()),edit.key(),edit.value());
    }
    private CompletableFuture<Bridge.Reply> saveProject(){
        if(activeSave!=null&&!activeSave.isDone())return activeSave;
        CompletableFuture<Bridge.Reply> result=new CompletableFuture<>();Bridge participant=bridge;
        activeSave=result;
        long projectId=snapshot==null?0:snapshot.project();
        List<java.util.function.Supplier<CompletableFuture<Void>>> flushes=new ArrayList<>();if(tools!=null)flushes.add(tools::flushDrafts);
        for(var view:views)flushes.add(view.reader()::flushDrafts);
        for(var graph:graphViews.values())flushes.add(graph::flushLiterals);
        for(var ui:uiViews.values())flushes.add(ui::commitDrafts);
        CompletableFuture<Void> flush=CompletableFuture.completedFuture(null);
        for(var task:flushes)flush=flush.thenComposeAsync(ignored->task.get(),this::edt);
        flush.whenComplete((v,error)->edt(()->{
            if(error!=null)result.completeExceptionally(error);else saveReady(participant,projectId,result);
        }));return result;
    }
    private void saveReady(Bridge participant,long projectId,CompletableFuture<Bridge.Reply> result){
        if(bridge!=participant||snapshot==null||snapshot.project()!=projectId||service==Bridge.Service.Error){result.completeExceptionally(new IOException("ui.session_changed"));return;}
        if(service==Bridge.Service.Loading){if(readyActions.size()>=32)result.completeExceptionally(new IOException("ui.queue_full"));else readyActions.addLast(()->saveReady(participant,projectId,result));return;}
        service=Bridge.Service.Loading;refreshDocumentCommands();
        participant.call(6).whenComplete((reply,error)->edt(()->{if(error!=null)result.completeExceptionally(error);else {try{scripts.saveAll();result.complete(reply);}catch(Exception sourceError){result.completeExceptionally(sourceError);}}}));
    }
    private void select(Bridge.Selection selection){pendingSelection=selection;flushSelection();}
    private void flushSelection(){
        if(!ready()||selecting||pendingSelection==null||!pendingDocumentCloses.isEmpty())return;
        var next=pendingSelection;pendingSelection=null;
        if(next.equals(snapshot.selection()))return;
        selecting=true;Bridge participant=bridge;
        (tools!=null&&tools.hasDraft(snapshot.selection().document())?tools.flushDrafts():CompletableFuture.<Void>completedFuture(null)).thenCompose(ignored->participant.call(9,Integer.toString(next.kind()),Long.toUnsignedString(next.document()),Long.toUnsignedString(next.element()),Long.toUnsignedString(next.component()),Long.toUnsignedString(next.part()))).whenComplete((reply,error)->edt(()->{
            if(bridge!=participant)return;selecting=false;if(error!=null)documentFailure(error);flushSelection();
        }));
    }
    private void refreshDocumentCommands(){
        boolean enabled=supports("create-document")&&!snapshot.playing();
        if(tools!=null)tools.documentCommandsEnabled(enabled);
        for(var view:views)view.reader().documentCommandsEnabled(enabled);
        long generation=bridge==null||bridge.latest()==null?0:bridge.latest().generation();
        boolean interactive=ready()&&pendingDocumentCloses.isEmpty();
        if(tools!=null)tools.sessionState(generation,interactive);
        for(var view:views)view.reader().sessionState(generation,interactive);
    }
    private Bridge.Document resolveDocument(VirtualFile file){
        var key=file.getUserData(PanelEditorProvider.DOCUMENT);
        return key==null||bridge==null||bridge.latest()==null?null:key.resolve(bridge.latest().generation(),snapshot).orElse(null);
    }
    private void selectDocument(VirtualFile file){
        var doc=resolveDocument(file);
        if(doc!=null&&snapshot.selection().document()!=doc.id())select(new Bridge.Selection(0,doc.id(),0));
    }
    private void openDocument(Bridge.Document document){
        if(!ready()){
            if(opened&&!closing&&bridge!=null&&snapshot!=null&&(service==Bridge.Service.Loading||!pendingDocumentCloses.isEmpty())){
                if(readyActions.size()>=32){documentFailure(new IOException("ui.queue_full"));return;}
                Bridge participant=bridge;long generation=participant.latest().generation(),projectId=snapshot.project();
                readyActions.addLast(()->{
                    if(bridge!=participant||snapshot==null||snapshot.project()!=projectId||participant.latest().generation()!=generation)return;
                    snapshot.documents().stream().filter(doc->doc.id()==document.id()&&doc.kind()==document.kind()).findFirst().ifPresent(this::openDocument);
                });
            }
            return;
        }
        var key=new Bridge.DocumentKey(bridge.latest().generation(),snapshot.project(),document.kind(),document.id());
        if(key.resolve(bridge.latest().generation(),snapshot).isEmpty())return;
        open(key.panel()+":"+Long.toUnsignedString(key.id()));
    }
    private void newDocument(int kind){newDocument(kind,"");}
    private void newDocument(int kind,String folder){
        if(!supports("create-document")||snapshot.playing()||!pendingDocumentCloses.isEmpty())return;
        Bridge participant=bridge;long generation=participant.latest().generation(),revision=snapshot.revision();
        String label=new String[]{"Scene","Prefab","Graph","UI Document","UI Flow"}[kind];
        String prefix=folder.startsWith("Documents/")?folder.substring(10)+"/":"";
        JTextField nameInput=new JTextField(label);JCheckBox defaults=new JCheckBox("Registered Health / Movement components",true);
        JPanel form=new JPanel(new GridLayout(0,1,6,6));form.add(new JLabel("Document name"));form.add(nameInput);if(kind==1)form.add(defaults);
        if(JOptionPane.showConfirmDialog(WindowManager.getInstance().getFrame(project),form,"New "+label,JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        String[] args=kind==1&&defaults.isSelected()?new String[]{"1",prefix+nameInput.getText(),"registered-components"}:new String[]{Integer.toString(kind),prefix+nameInput.getText()};
        participant.callAt(generation,revision,15,args).whenComplete((reply,error)->edt(()->{
            if(error!=null){documentFailure(error);return;}
            if(bridge!=participant||bridge.latest().generation()!=reply.generation())return;
            reply.snapshot().documents().stream().filter(d->d.id()==reply.snapshot().selection().document()).findFirst().ifPresent(this::openDocument);
        }));
    }
    private void renameDocument(){
        if(!supports("rename-document")||snapshot.playing())return;
        snapshot.documents().stream().filter(d->d.id()==snapshot.selection().document())
            .findFirst().ifPresent(doc->documentAction("rename",doc));
    }
    private void documentAction(String action,Bridge.Document selected){
        if(!supports(action.equals("rename")?"rename-document":"document-lifecycle")||snapshot.playing()||
            snapshot.documents().stream().noneMatch(doc->doc.id()==selected.id()))return;
        Bridge participant=bridge;
        long generation=participant.latest().generation(),revision=snapshot.revision();
        String id=Long.toUnsignedString(selected.id());
        CompletableFuture<Bridge.Reply> request;
        if(action.equals("delete")){
            if(selected.id()==snapshot.entry())return;
            if(Messages.showYesNoDialog(project,"Delete "+selected.name()+"? Its open tabs will close. You can undo the deletion.",
                "Delete Document",Messages.getWarningIcon())!=Messages.YES)return;
            request=participant.callAt(generation,revision,35,"delete",id);
        }else if(action.equals("move")){
            if(snapshot.storage()!=2)return;
            String old=selected.name();int slash=old.lastIndexOf('/');
            String folder=Messages.showInputDialog(project,"Destination folder inside Documents (empty = Documents root)","Move Document",Messages.getQuestionIcon(),slash<0?"":old.substring(0,slash),null);
            if(folder==null)return;
            try{
                Path base=Path.of(snapshot.path()).getParent().toRealPath().resolve("Documents");Files.createDirectories(base);Path target=base.resolve(folder).normalize();
                if(Path.of(folder).isAbsolute()||!target.startsWith(base)||!target.toRealPath().startsWith(base.toRealPath()))throw new IOException("Choose an existing folder inside Documents");
                String name=old.substring(slash+1);String destination=base.relativize(target).toString().replace('\\','/');
                request=participant.callAt(generation,revision,5,id,destination.isEmpty()?name:destination+"/"+name);
            }catch(IOException failure){documentFailure(failure);return;}
        }else{
            boolean duplicate=action.equals("duplicate");
            String title=duplicate?"Duplicate Document":"Rename Document";
            String name=Messages.showInputDialog(project,"Document name",title,Messages.getQuestionIcon(),
                selected.name()+(duplicate?" Copy":""),null);
            if(name==null)return;
            request=duplicate?participant.callAt(generation,revision,35,"duplicate",id,name)
                :participant.callAt(generation,revision,5,id,name);
        }
        request.whenComplete((reply,error)->edt(()->{
            if(bridge!=participant||participant.latest().generation()!=generation)return;
            if(error!=null){documentFailure(error);return;}
            if(action.equals("duplicate")){
                reply.snapshot().documents().stream().filter(doc->doc.id()==reply.snapshot().selection().document())
                    .findFirst().ifPresent(this::openDocument);
            }else if(action.equals("delete")){
                var iterator=documents.values().iterator();
                while(iterator.hasNext()){
                    VirtualFile file=iterator.next();
                    var key=file.getUserData(PanelEditorProvider.DOCUMENT);
                    if(key!=null&&key.id()==selected.id()&&key.generation()==generation){
                        iterator.remove();
                        ((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).closeFile(file,true,true);
                    }
                }
            }
        }));
    }
    private void documentFailure(Throwable error){
        failure(error);if(smoke)return;
        while(error.getCause()!=null)error=error.getCause();
        Messages.showErrorDialog(project,error.getMessage(),"Document operation failed");
    }
    private void reportProblem(String message){
        if(!opened||tools==null)return;
        tools.problem(message);
        open("problems");
    }
    private void refreshDocument(DocumentView view){
        var key=view.file().getUserData(PanelEditorProvider.DOCUMENT);if(key==null)return;
        var doc=resolveDocument(view.file());
        var graph = graphViews.get(view);
        if (doc != null && graph != null && !graph.identity().equals(key)) installGraph(view, key);
        var ui=uiViews.get(view);if(doc!=null&&ui!=null&&!ui.identity().equals(key))installUi(view,key);
        view.title().setText(doc==null?"Document missing or stale — refresh/open from Project Explorer":
            doc.name()+" · ID "+Long.toUnsignedString(doc.id())+" · Revision "+doc.revision()+(doc.dirty()?" · Unsaved":""));
        if(doc!=null){
            Boolean old=view.file().getUserData(PanelEditorProvider.DIRTY);view.file().putUserData(PanelEditorProvider.DIRTY,doc.dirty());
            if(!Objects.equals(old,doc.dirty())){
                for(FileEditor editor:FileEditorManager.getInstance(project).getAllEditors(view.file()))if(editor instanceof PanelEditorProvider.Editor bound)bound.modified(Boolean.TRUE.equals(old),doc.dirty());
                FileEditorManager.getInstance(project).updateFilePresentation(view.file());
            }
        }
        if(doc!=null&&!view.file().getName().equals(doc.name()))ApplicationManager.getApplication().runWriteAction(()->{
            try{view.file().rename(this,doc.name());FileEditorManager.getInstance(project).updateFilePresentation(view.file());}catch(IOException error){failure(error);}
        });
    }
    private ToolWindow group(String id,ToolWindowAnchor anchor,boolean split){
        ToolWindow tool=ToolWindowManager.getInstance(project).registerToolWindow(anchor==ToolWindowAnchor.BOTTOM?RegisterToolWindowTask.closable(id,com.intellij.icons.AllIcons.Toolwindows.ToolWindowMessages,anchor):RegisterToolWindowTask.notClosable(id,anchor));
        tool.getComponent().putClientProperty(com.intellij.openapi.wm.impl.content.ToolWindowContentUi.HIDE_ID_LABEL,"true");
        com.intellij.openapi.wm.impl.content.ToolWindowContentUi.setAllowTabsReordering(tool,true);
        tool.setStripeTitle(id.replace("Epidemic ",""));
        tool.getComponent().setMinimumSize(new Dimension(0,0));
        tool.setContentUiType(ToolWindowContentUiType.TABBED,null);tool.setSplitMode(split,null);groups.put(id,tool);return tool;
    }
    private void workspace(Bridge.Snapshot value){
        snapshot=value;opened=true;launcher.setVisible(false);
        // Reconnect explicitly rebinds presentation keys only after the native
        // project and document identities have been confirmed in a new snapshot.
        for(VirtualFile file:documents.values()){
            var old=file.getUserData(PanelEditorProvider.DOCUMENT);
            if(old!=null&&old.project()==value.project())file.putUserData(PanelEditorProvider.DOCUMENT,
                new Bridge.DocumentKey(bridge.latest().generation(),old.project(),old.kind(),old.id()));
        }
        for(var view:views)refreshDocument(view);
        refreshDocumentCommands();
        if(!assetQuery.isEmpty())bridge.call(28,assetQuery).whenComplete((r,e)->{if(e!=null)edt(()->documentFailure(e));});
        if(reconnectSelection!=null){
            var wanted=reconnectSelection;reconnectSelection=null;
            if(wanted.document()==0||wanted.kind()==0&&value.documents().stream().anyMatch(d->d.id()==wanted.document())||value.nodes().stream().anyMatch(n->n.selection().equals(wanted)))select(wanted);
        }
        CompletableFuture.runAsync(()->{try{recent.opened(value);}catch(IOException e){throw new UncheckedIOException(e);}},io).exceptionally(e->{edt(()->failure(e));return null;});
        if(tools==null){
            tools=reader();tools.refresh(snapshot);
            navigation=group("Epidemic Navigation",ToolWindowAnchor.LEFT,false);
            primary=group("Epidemic Inspector",ToolWindowAnchor.RIGHT,false);
            secondary=group("Epidemic Context",ToolWindowAnchor.RIGHT,true);
            bottom=group("Epidemic Output",ToolWindowAnchor.BOTTOM,false);
            add("project.explorer",navigation);var sceneHierarchy=group("Scene Hierarchy",ToolWindowAnchor.LEFT,false);add("scene.hierarchy",sceneHierarchy);sceneHierarchy.hide(null);navigation.getContentManager().setSelectedContent(contents.get("project.explorer"));var uiHierarchy=group("UI Hierarchy",ToolWindowAnchor.LEFT,false);add("ui.hierarchy",uiHierarchy);uiHierarchy.hide(null);
            installActions();
        }
        boolean initialDocuments=documents.isEmpty();
        JFrame frame=WindowManager.getInstance().getFrame(project);require(frame!=null,"No IntelliJ frame");
        if(Boolean.getBoolean("epidemic.ui.standalone")){
            // The SDK container is infrastructure, not the user's game project.
            // A persisted IDE Project window can otherwise cover Navigation.
            var ideProject=ToolWindowManager.getInstance(project).getToolWindow("Project");
            if(ideProject!=null){ideProject.hide(null);ideProject.setAvailable(false,null);}
        }
        if(initialDocuments){
            if(!smoke&&Boolean.getBoolean("epidemic.ui.standalone"))frame.setExtendedState(frame.getExtendedState()|Frame.MAXIMIZED_BOTH);
            else {frame.setExtendedState(Frame.NORMAL);frame.setSize(1280,800);}
            for(String id:List.of("game.view","scene.editor","graph.editor","code.space"))open(id);
            open("scene.editor");context("Scene");navigation.show(null);primary.show(null);secondary.show(null);
        }
        frame.setVisible(true);
        record("PASS Platform native project="+Long.toUnsignedString(snapshot.project())+" documents="+snapshot.documents().size()+" tool contents="+navigation.getContentManager().getContentCount()+" FileEditorProvider="+PanelEditorProvider.class.getName());
        if(initialDocuments&&(smoke||!Files.exists(profile.resolve("platform-panels.properties"))))later(400,()->{
            if(navigation instanceof com.intellij.openapi.wm.ex.ToolWindowEx left)left.stretchWidth(260-navigation.getComponent().getWidth());
            if(primary instanceof com.intellij.openapi.wm.ex.ToolWindowEx right)right.stretchWidth(320-primary.getComponent().getWidth());
        });
        if(smoke){
            if(recoveringSmoke)later(500,()->{
                require(snapshot.project()==recoveryProject&&views.size()==recoveryViews&&Set.copyOf(views).equals(recoveryReaders)&&frame.getBounds().equals(recoveryBounds),"Reconnect duplicated/lost project, view identities or frame bounds");
                for(var view:views)if(view.file().getUserData(PanelEditorProvider.DOCUMENT)!=null)require(resolveDocument(view.file())!=null&&!view.title().getText().startsWith("Document missing"),"Reconnect left a stale document view");
                record("PASS Platform crash/reconnect: same project identity and view instances; single replacement companion");smokeCloseAllViews();
            });else later(1800,()->{if(Boolean.getBoolean("epidemic.ui.smoke.gameUiOnly"))smokeArena();else verify();});
        }else if(initialDocuments&&Files.exists(profile.resolve("platform-panels.properties")))restorePanels();
    }
    private void add(String id,ToolWindow window){
        Content content=contents.get(id);
        if(content==null||com.intellij.openapi.util.Disposer.isDisposed(content)){content=ContentFactory.getInstance().createContent(id.equals("code.properties")?scripts.properties():tools.view(id),catalog.panel(id).label(),true);contents.put(id,content);content.setCloseable(true);}
        if(saveAction!=null)registerWorkspaceShortcuts(content.getComponent());
        if(content.getManager()!=window.getContentManager()){
            if(content.getManager()!=null)content.getManager().removeContent(content,false);
            window.getContentManager().addContent(content);
        }targets.put(id,window.getId());
    }
    private void context(String value){
        if(tools==null||value.equals(context))return;
        for(ToolWindow window:List.of(primary,secondary)){
            Content selected=window.getContentManager().getSelectedContent();
            if(selected!=null)selectedContextTabs.put(context+":"+window.getId(),selected);
        }
        context=value;
        for(ToolWindow window:List.of(primary,secondary)){
            String anchor=window==primary?"dock.center.right.primary":"dock.center.right.secondary";
            // Keep the group populated throughout a context switch. Removing its
            // last tab first makes Platform collapse and rebuild the splitter.
            catalog.panels().stream().filter(p->p.anchor().equals(anchor)&&p.context().equals(value)&&p.initial()).sorted(Comparator.comparingInt(Catalog.Panel::order)).forEach(p->add(p.id(),window));
            for(Content content:window.getContentManager().getContents()){
                String id=contents.entrySet().stream().filter(e->e.getValue()==content).map(Map.Entry::getKey).findFirst().orElse("");
                // A user-moved Window-mode group is preserved by IntelliJ; do not steal its contents.
                if(window.getType()==ToolWindowType.DOCKED&&catalog.contains(id)&&catalog.panel(id).context().equals(value)==false)window.getContentManager().removeContent(content,false);
            }
            Content previous=selectedContextTabs.get(value+":"+window.getId());
            if(previous!=null&&previous.getManager()==window.getContentManager())window.getContentManager().setSelectedContent(previous);
            else if(window.getContentManager().getContentCount()>0)window.getContentManager().setSelectedContent(window.getContentManager().getContent(0));
        }
    }
    public void open(String id){
        if(!opened)return;Catalog.Panel panel=catalog.panel(id);
        if(panel.anchor().equals("dock.center.documents")){
            Bridge.DocumentKey identity=null;Bridge.Document document=null;
            if(id.contains(":")){
                long nativeId=Long.parseUnsignedLong(id.substring(id.indexOf(':')+1));
                document=snapshot.documents().stream().filter(d->d.id()==nativeId).findFirst().orElse(null);
                if(document==null)return;
                identity=new Bridge.DocumentKey(bridge.latest().generation(),snapshot.project(),document.kind(),nativeId);
                if(!id.startsWith(identity.panel()+":"))return;
            }
            VirtualFile file=documents.get(id);
            if(file==null){LightVirtualFile created=new LightVirtualFile(document==null?panel.label():document.name(),"");created.putUserData(PanelEditorProvider.PANEL,id);created.putUserData(PanelEditorProvider.DOCUMENT,identity);created.putUserData(PanelEditorProvider.OWNER,this);documents.put(id,created);file=created;}
            FileEditorManager manager=FileEditorManager.getInstance(project);manager.openFile(file,true);manager.setSelectedEditor(file,"epidemic.platform.panel");selectedPanel=id;context(Catalog.context(id));
            selectDocument(file);refreshUiTools();edt(PlatformSession.this::refreshUiTools);
        }else{
            ToolWindow target=groups.get(targets.get(id));
            if(target==null)target=panel.anchor().equals("dock.left.navigation")?navigation:panel.anchor().equals("dock.bottom.global")?bottom:panel.anchor().equals("dock.center.right.secondary")?secondary:primary;
            add(id,target);target.getContentManager().setSelectedContent(contents.get(id));target.show(null);
        }
    }
    public DocumentView documentView(VirtualFile file){
        String id=file.getUserData(PanelEditorProvider.PANEL);
        UiPanels reader=reader();reader.refresh(snapshot);JPanel root=new JPanel(new BorderLayout());root.setMinimumSize(new Dimension(0,0));root.setPreferredSize(new Dimension(640,480));
        DefaultActionGroup commands=new DefaultActionGroup();commands.add(saveAction);
        commands.add(undoAction);commands.add(redoAction);
        commands.addSeparator();commands.add(playAction);commands.add(stopAction);commands.add(action("Build · F9",()->{},()->false));
        commands.add(action("Jobs",()->open("background.jobs"),()->opened));commands.add(action("Find Panel",this::palette,()->opened));
        ActionToolbar toolbar=ActionManager.getInstance().createActionToolbar("Epidemic.Document.Toolbar",commands,true);toolbar.setTargetComponent(root);
        JPanel header=new JPanel(new BorderLayout());
        if(!Boolean.getBoolean("epidemic.ui.standalone"))header.add(toolbar.getComponent(),BorderLayout.NORTH);
        JLabel title=new JLabel();if(file.getUserData(PanelEditorProvider.DOCUMENT)!=null)header.add(title,BorderLayout.SOUTH);root.add(header,BorderLayout.NORTH);root.add(id.equals("code.space")?scripts.panel():reader.view(id));
        registerWorkspaceShortcuts(root);
        DocumentView view=new DocumentView(reader,root,file,title);views.add(view);
        var identity = file.getUserData(PanelEditorProvider.DOCUMENT);
        if (identity != null && identity.kind() == 2 && supports("graph-authoring")) installGraph(view, identity);
        if(identity!=null&&identity.kind()>=3&&supports("game-ui-authoring"))installUi(view,identity);
        root.addHierarchyListener(event->{if((event.getChangeFlags()&(HierarchyEvent.PARENT_CHANGED|HierarchyEvent.SHOWING_CHANGED))!=0)edt(()->{
            installCheckedTabClose(file);
            guardFloatingWindow(view);
        });});
        edt(()->installCheckedTabClose(file));
        refreshDocument(view);refreshDocumentCommands();return view;
    }
    private JComponent uiTool(String id){
        // FileEditor creation precedes its registration in FileEditorManager. Resolve
        // by the active file identity as well as the Editor instance on that first turn.
        var manager=FileEditorManager.getInstance(project);var selected=manager.getSelectedEditor();
        epidemic.editor.GameUiDesigner active=activeDocumentView!=null&&activeDocumentView.component().isShowing()?uiViews.get(activeDocumentView):null;
        if(active==null&&selected instanceof PanelEditorProvider.Editor editor)active=uiViews.get(editor.view);
        if(active==null){var file=documents.get(selectedPanel);active=uiViews.entrySet().stream().filter(e->e.getKey().file()==file).map(Map.Entry::getValue).findFirst().orElse(null);}
        if(active==null)return null;
        return id.equals("ui.palette")?active.palette():id.equals("ui.hierarchy")?active.hierarchy():active.inspector();
    }
    private void activateDocumentView(DocumentView view){
        if(!views.contains(view)||!opened)return;
        String id=view.file().getUserData(PanelEditorProvider.PANEL);if(id==null)return;
        if(activeDocumentView==view&&selectedPanel.equals(id))return;
        activeDocumentView=view;selectedPanel=id;context(Catalog.context(id));selectDocument(view.file());refreshUiTools();
        var ui=uiViews.get(view);if(ui!=null)ui.activate();
    }
    private void activateWindowEditor(Window window){
        views.stream().filter(view->view.component().isShowing()&&SwingUtilities.getWindowAncestor(view.component())==window).findFirst().ifPresent(this::activateDocumentView);
    }
    private void refreshUiTools(){if(bridge==null||bridge.latest()==null)return;if(tools!=null)tools.gameUi(bridge.latest().ui());for(var view:views)view.reader().gameUi(bridge.latest().ui());}
    private void installUi(DocumentView view,Bridge.DocumentKey identity){
        var old=uiViews.remove(view);if(old!=null)old.close();
        var ui=new epidemic.editor.GameUiDesigner(identity,()->bridge==null?null:bridge.latest(),this::graphCommand);uiViews.put(view,ui);ui.draftChanged(()->{FileEditorManager.getInstance(project).updateFilePresentation(view.file());refreshDocumentCommands();});
        var root=(JPanel)view.component();var center=((BorderLayout)root.getLayout()).getLayoutComponent(BorderLayout.CENTER);if(center!=null)root.remove(center);root.add(ui.component(),BorderLayout.CENTER);root.revalidate();root.repaint();ui.refresh(bridge.latest());refreshUiTools();
    }
    private void installGraph(DocumentView view, Bridge.DocumentKey identity) {
        var old = graphViews.remove(view);
        if (old != null) com.intellij.openapi.util.Disposer.dispose(old);
        var graph = new GraphEditor(identity, () -> bridge == null ? null : bridge.latest(),
            this::graphCommand,referenceDrag);
        for(var binding:new String[][]{{"control C","copy"},{"control V","paste"},{"control X","cut"},{"control D","duplicate"},{"DELETE","delete"}}){
            final String action=binding[1];new AnAction(){public void actionPerformed(AnActionEvent e){graph.shortcut(action);}}.registerCustomShortcutSet(CustomShortcutSet.fromString(binding[0]),graph.component(),graph);
        }
        graphViews.put(view, graph);
        var root = view.component();
        var center = ((BorderLayout)root.getLayout()).getLayoutComponent(BorderLayout.CENTER);
        if (center != null) root.remove(center);
        root.add(graph.component(), BorderLayout.CENTER); root.revalidate(); root.repaint();
    }
    private CompletableFuture<Bridge.Reply> graphCommand(long generation,long revision,int operation,String... args){
        if(operation==38&&args.length>0&&args[0].equals("run")&&!allowScriptExecution())return CompletableFuture.failedFuture(new IOException("script.execution_cancelled"));
        var current=bridge.latest();
        if(current==null||current.snapshot()==null||current.generation()!=generation||current.snapshot().revision()!=revision)return CompletableFuture.failedFuture(new IOException("ui.stale_revision"));
        if(operation==6)return saveProject();
        boolean draft=operation!=40&&tools!=null&&tools.hasDraft(current.snapshot().selection().document());
        var flushed=draft?tools.flushDrafts():CompletableFuture.<Void>completedFuture(null);
        var response=flushed.thenCompose(ignored->bridge.callAt(generation,draft?bridge.latest().snapshot().revision():revision,operation,args));
        response.whenComplete((reply,error)->{if(error!=null&&!smoke)edt(()->reportProblem(error.getMessage()));
            if(error==null&&operation==40&&args.length>0&&args[0].equals("jump"))edt(()->reply.snapshot().documents().stream().filter(d->d.id()==reply.snapshot().selection().document()).findFirst().ifPresent(this::openDocument));
        });return response;
    }
    JComponent preferredFocus(DocumentView view) {
        var graph = graphViews.get(view);
        var ui=uiViews.get(view);return ui!=null?ui.preferredFocus():graph == null ? view.component() : graph.preferredFocus();
    }
    public void release(DocumentView view){
        if(activeDocumentView==view)activeDocumentView=null;
        scripts.releasePanel(view.component());
        views.remove(view);
        var ui=uiViews.remove(view);if(ui!=null)ui.close();
        var graph = graphViews.remove(view);
        if (graph != null) com.intellij.openapi.util.Disposer.dispose(graph);
        Object shortcuts=view.component().getClientProperty("epidemic.shortcuts");
        if(shortcuts instanceof Disposable lifetime)com.intellij.openapi.util.Disposer.dispose(lifetime);
        view.component().putClientProperty("epidemic.shortcuts",null);
        view.component().removeAll();
    }
    public boolean documentModified(VirtualFile file){var doc=resolveDocument(file);return doc!=null&&(doc.dirty()||uiViews.values().stream().anyMatch(ui->ui.identity().id()==doc.id()&&ui.hasDrafts()));}
    private boolean documentNeedsClosePrompt(VirtualFile file){
        var doc=resolveDocument(file);
        return doc!=null&&(doc.dirty()||tools!=null&&tools.hasDraft(doc.id())||
            views.stream().anyMatch(view->view.reader().hasDraft(doc.id()))||uiViews.values().stream().anyMatch(ui->ui.identity().id()==doc.id()&&ui.hasDrafts()));
    }
    private void installCheckedTabClose(VirtualFile file){
        if(file.getUserData(PanelEditorProvider.DOCUMENT)==null)return;
        var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);
        for(var window:manager.getWindows()){
            var tabs=window.getTabbedPane().getTabs();
            var component=tabs.getComponent();
            if(component.getClientProperty("epidemic.scene.wheel")==null){
                for(var listener:component.getMouseWheelListeners()){
                    component.removeMouseWheelListener(listener);
                    component.addMouseWheelListener(event->{
                        var deepest=SwingUtilities.getDeepestComponentAt(component,event.getX(),event.getY());
                        if(!event.isConsumed()&&!(deepest instanceof NativeViewport))listener.mouseWheelMoved(event);
                    });
                }
                component.putClientProperty("epidemic.scene.wheel",Boolean.TRUE);
            }
            var tab=tabs.findInfo(file);
            if(tab==null||!(tab.getTabLabelActions() instanceof DefaultActionGroup existing))continue;
            var group=new DefaultActionGroup();
            boolean changed=false;
            for(var action:existing.getChildren(ActionManager.getInstance())){
                if(action instanceof com.intellij.openapi.fileEditor.impl.tabActions.CloseTab){
                    group.add(new CheckedTabClose(file,window,action));
                    changed=true;
                }else group.add(action);
            }
            if(changed)tab.setTabLabelActions(group,"EditorTab");
        }
    }
    private final class CheckedTabClose extends com.intellij.openapi.project.DumbAwareAction {
        private final VirtualFile file;
        private final com.intellij.openapi.fileEditor.impl.EditorWindow window;
        private final AnAction original;
        CheckedTabClose(VirtualFile file,com.intellij.openapi.fileEditor.impl.EditorWindow window,AnAction original){
            this.file=file;this.window=window;this.original=original;copyFrom(original);
        }
        @Override public ActionUpdateThread getActionUpdateThread(){return original.getActionUpdateThread();}
        @Override public void update(AnActionEvent event){original.update(event);}
        @Override public void actionPerformed(AnActionEvent event){
            if(canCloseDocument(file,window))original.actionPerformed(event);
        }
    }
    public boolean canCloseDocument(VirtualFile file){
        if(file.getUserData(PanelEditorProvider.DOCUMENT)==null)return true;
        var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);
        var current=manager.getCurrentWindow();
        var target=current!=null&&current.getComposite(file)!=null?current:
            Arrays.stream(manager.getWindows()).filter(window->window.getComposite(file)!=null).findFirst().orElse(null);
        return canCloseDocument(file,target);
    }
    private void closeTabChecked(VirtualFile file,com.intellij.openapi.fileEditor.impl.EditorWindow target){
        if(opened&&target!=null&&target.getComposite(file)!=null&&canCloseDocument(file,target))
            ((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).closeFile(file,target);
    }
    private boolean canCloseDocument(VirtualFile file,com.intellij.openapi.fileEditor.impl.EditorWindow target){
        if(activeSave!=null&&!activeSave.isDone()){
            activeSave.whenComplete((reply,error)->{if(error==null)edt(()->closeTabChecked(file,target));});return false;
        }
        if(!ready()){
            if(service==Bridge.Service.Loading&&readyActions.size()<32){
                readyActions.addLast(()->closeTabChecked(file,target));
            }
            return false;
        }
        if(!documentNeedsClosePrompt(file))return true;
        if(!ready()||pendingDocumentCloses.contains(file))return false;
        int decision=promptDocumentClose(file);
        requestDocumentClose(file,decision,null,target);return false;
    }
    private int promptDocumentClose(VirtualFile file){if(smoke&&smokeWindowChoice!=null){smokeClosePrompts++;return smokeWindowChoice;}return Messages.showYesNoCancelDialog(project,"Save all project changes, or discard only this document? Other documents and imported assets are retained.","Close "+file.getName(),"Save All","Discard Document","Cancel",Messages.getQuestionIcon());}
    private void guardFloatingWindow(DocumentView view){
        Window window=SwingUtilities.getWindowAncestor(view.component());
        if(window==null||window==WindowManager.getInstance().getFrame(project)||floatingGuards.containsKey(window))return;
        if(smoke)record("INFO F0 floating candidate="+window.getClass().getName()+" showing="+window.isShowing()+" listeners="+Arrays.stream(window.getWindowListeners()).map(listener->listener.getClass().getName()).toList());
        // Platform 253 closes DockWindow contents without VirtualFilePreCloseCheck.
        // Keep its original lifecycle/docking handler, gating only native dirty close.
        List<WindowListener> originals=Arrays.stream(window.getWindowListeners()).filter(listener->Set.of("com.intellij.ui.docking.impl.DockWindow$installListeners$1","com.intellij.openapi.ui.FrameWrapper$createContents$windowListener$1").contains(listener.getClass().getName())).toList();
        if(originals.size()!=2)return;
        WindowAdapter guard=new WindowAdapter(){
            @Override public void windowClosing(WindowEvent event){com.intellij.openapi.application.WriteIntentReadAction.run((Runnable)()->closeFloatingWindow(window,smoke?smokeWindowChoice:null));}
            @Override public void windowClosed(WindowEvent event){floatingGuards.remove(window);originals.forEach(listener->listener.windowClosed(event));}
            @Override public void windowOpened(WindowEvent event){originals.forEach(listener->listener.windowOpened(event));}
            @Override public void windowIconified(WindowEvent event){originals.forEach(listener->listener.windowIconified(event));}
            @Override public void windowDeiconified(WindowEvent event){originals.forEach(listener->listener.windowDeiconified(event));}
            @Override public void windowActivated(WindowEvent event){originals.forEach(listener->listener.windowActivated(event));edt(()->activateWindowEditor(window));}
            @Override public void windowDeactivated(WindowEvent event){originals.forEach(listener->listener.windowDeactivated(event));}
        };
        originals.forEach(window::removeWindowListener);window.addWindowListener(guard);floatingGuards.put(window,new FloatingGuard(originals,guard));
    }
    private void closeFloatingWindow(Window window,Integer suppliedDecision){
        FloatingGuard guard=floatingGuards.get(window);if(guard==null||!window.isDisplayable())return;
        if(activeSave!=null&&!activeSave.isDone()){activeSave.whenComplete((reply,error)->{if(error==null)edt(()->closeFloatingWindow(window,suppliedDecision));});return;}
        if(!ready()){
            if(service==Bridge.Service.Loading&&readyActions.size()<32)readyActions.addLast(()->closeFloatingWindow(window,suppliedDecision));
            return;
        }
        var dirty=views.stream().filter(view->SwingUtilities.getWindowAncestor(view.component())==window).map(DocumentView::file).filter(this::documentNeedsClosePrompt).findFirst();
        if(dirty.isEmpty()){var event=new WindowEvent(window,WindowEvent.WINDOW_CLOSING);guard.originals().forEach(listener->listener.windowClosing(event));return;}
        int decision=suppliedDecision==null?promptDocumentClose(dirty.get()):suppliedDecision;
        var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);
        var target=Arrays.stream(manager.getWindows()).filter(editor->editor.getComposite(dirty.get())!=null&&SwingUtilities.getWindowAncestor(editor.getTabbedPane().getComponent())==window).findFirst().orElse(null);
        requestDocumentClose(dirty.get(),decision,()->closeFloatingWindow(window,null),target);
    }
    private void requestDocumentClose(VirtualFile file,int decision,Runnable afterClose,com.intellij.openapi.fileEditor.impl.EditorWindow target){
        if(decision==Messages.CANCEL||pendingDocumentCloses.contains(file))return;
        if(!ready()){
            if(service==Bridge.Service.Loading&&readyActions.size()<32)readyActions.addLast(()->{if(opened&&(!rejectedCommand||decision==Messages.NO))requestDocumentClose(file,decision,afterClose,target);});
            return;
        }
        if(target==null||target.getComposite(file)==null){documentFailure(new IOException("ui.document_window_missing"));return;}
        var doc=resolveDocument(file);if(doc==null){pendingDocumentCloses.remove(file);return;}
        Bridge participant=bridge;var identity=file.getUserData(PanelEditorProvider.DOCUMENT);
        if(decision==Messages.NO){if(tools!=null)tools.cancelDrafts(doc.id());for(var view:views)view.reader().cancelDrafts(doc.id());for(var ui:uiViews.values())if(ui.identity().id()==doc.id())ui.cancelDrafts();}
        if(decision==Messages.NO&&!doc.dirty()){
            ((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).closeFile(file,target);
            if(afterClose!=null)edt(afterClose);
            return;
        }
        var operation=decision==Messages.YES?saveProject():participant.callAt(identity.generation(),snapshot.revision(),17,Long.toUnsignedString(doc.id()));
        pendingDocumentCloses.add(file);
        refreshDocumentCommands();
        operation.whenComplete((reply,error)->edt(()->{
            pendingDocumentCloses.remove(file);
            if(bridge!=participant)return;
            if(error!=null){documentFailure(error);refreshDocumentCommands();return;}
            if(identity.project()==snapshot.project()&&target.getComposite(file)!=null)((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).closeFile(file,target);
            refreshDocumentCommands();flushSelection();
            if(afterClose!=null)edt(afterClose);
            if(!readyActions.isEmpty())edt(readyActions.removeFirst());
        }));
    }
    private boolean ready(){return opened&&!closing&&pendingDocumentCloses.isEmpty()&&bridge!=null&&service==Bridge.Service.Ready&&snapshot!=null;}
    private boolean supports(String capability){return ready()&&bridge.latest()!=null&&bridge.latest().capabilities().contains(capability);}
    private boolean canClone(){return supports("clone-folder")&&snapshot.storage()==2&&!snapshot.dirty();}
    private boolean allowScriptExecution(){
        return snapshot==null||snapshot.graphs().stream().flatMap(g->g.catalogue().stream()).noneMatch(t->t.category().equals("C#"))||scripts.trustExecution();
    }
    private boolean playbackAvailable(String capability){return opened&&!closing&&pendingDocumentCloses.isEmpty()&&bridge!=null&&snapshot!=null&&service!=Bridge.Service.Error&&service!=Bridge.Service.Unavailable&&bridge.latest()!=null&&bridge.latest().capabilities().contains(capability);}
    private void playback(boolean play){
        if(!playbackAvailable(play?"play":"stop"))return;
        var current=bridge.latest();features.dispatch(playFeature,true,()->runtimeCommand(current.runtime().connection(),current.generation(),current.runtime().session(),play?"play":"stop",new String[0]).whenComplete((reply,error)->{if(error!=null)edt(()->documentFailure(error));}));
    }
    private void togglePlayback(){if(playbackAvailable("play")&&playbackAvailable("stop"))playback(!snapshot.playing());}
    private void cloneProject(){
        if(!canClone())return;
        Bridge participant=bridge;long generation=participant.latest().generation(),revision=snapshot.revision();
        Path source=Path.of(snapshot.path()).getParent(),parentPath=source.getParent();
        JTextField name=new JTextField(source.getFileName()==null?"Project Copy":source.getFileName()+" Copy");
        JTextField parent=new JTextField(parentPath==null?System.getProperty("user.home"):parentPath.toString());
        JPanel form=new JPanel(new GridLayout(0,1,6,6));form.add(new JLabel("Clone folder name"));form.add(name);form.add(new JLabel("Parent directory"));form.add(parent);
        JFrame owner=WindowManager.getInstance().getFrame(project);
        if(JOptionPane.showConfirmDialog(owner,form,"Clone Saved Project",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        try{
            if(!ProjectNames.valid(name.getText())||parent.getText().isBlank())throw new IOException("Invalid clone folder name or parent");
            Path destination=Path.of(parent.getText()).resolve(name.getText()).toAbsolutePath();
            if(!Files.isDirectory(destination.getParent()))throw new IOException("Clone parent directory does not exist");
            features.dispatch(lifecycleFeature,canClone(),()->participant.callAt(generation,revision,12,destination.toString()).whenComplete((reply,error)->edt(()->{
                if(error!=null)failure(error);else Messages.showInfoMessage(project,"Saved project cloned to:\n"+destination,"Clone Project");
            })));
        }catch(IOException|RuntimeException error){failure(error);}
    }
    private void installUiStarter(){
        if(!ready()||snapshot.playing()||snapshot.storage()!=2)return;Bridge participant=bridge;long projectId=snapshot.project(),generation=participant.latest().generation();Path base=Path.of(snapshot.path()).getParent();
        if(snapshot.documents().stream().anyMatch(d->d.name().equals("UI/MainMenu"))){documentFailure(new IOException("ui.starter_already_exists"));return;}
        CompletableFuture.supplyAsync(()->{try{return ScriptWorkspace.installUiFontFiles(base);}catch(IOException error){throw new CompletionException(error);}},io).thenCompose(font->{checkArenaContext(participant,projectId,generation);if(participant.latest().ui().sampleFont()!=0)return CompletableFuture.completedFuture(participant.latest());return awaitUiIdle(participant,projectId,generation,200).thenCompose(idle->participant.call(37,"UI/Fonts")).thenCompose(r->participant.call(18,Long.toUnsignedString(participant.latest().snapshot().assetRevision()),font.toString(),"UI/Fonts/NotoSans.ttf"));})
            .thenCompose(reply->awaitUiFont(participant,projectId,generation,200)).thenCompose(reply->{checkArenaContext(participant,projectId,generation);return participant.call(44,"starter",Long.toUnsignedString(reply.ui().sampleFont()));})
            .whenComplete((reply,error)->edt(()->{if(error!=null){documentFailure(error);return;}reply.snapshot().documents().stream().filter(d->d.id()==reply.snapshot().selection().document()).findFirst().ifPresent(this::openDocument);}));
    }
    private CompletableFuture<Bridge.Reply> awaitUiIdle(Bridge participant,long projectId,long generation,int remaining){
        checkArenaContext(participant,projectId,generation);
        return participant.call(26).thenCompose(reply->{
            if(reply.snapshot().playing())return CompletableFuture.failedFuture(new IOException("UI setup requires Stop"));
            if((reply.snapshot().flags()&16)==0)return CompletableFuture.completedFuture(reply);
            if(remaining==0)return CompletableFuture.failedFuture(new IOException("UI setup asset jobs timeout"));
            return CompletableFuture.runAsync(()->{},CompletableFuture.delayedExecutor(100,TimeUnit.MILLISECONDS,io)).thenCompose(v->awaitUiIdle(participant,projectId,generation,remaining-1));
        });
    }
    private CompletableFuture<Bridge.Reply> awaitUiFont(Bridge participant,long projectId,long generation,int remaining){
        checkArenaContext(participant,projectId,generation);if(remaining==0)return CompletableFuture.failedFuture(new IOException("UI font import timeout"));
        return participant.call(26).thenCompose(reply->{if(reply.ui().sampleFont()!=0)return CompletableFuture.completedFuture(reply);for(var event:reply.snapshot().assetState().events())if(event.kind()==3&&event.source().equals("UI/Fonts/NotoSans.ttf"))return CompletableFuture.failedFuture(new IOException(event.diagnostic()));return CompletableFuture.runAsync(()->{},CompletableFuture.delayedExecutor(100,TimeUnit.MILLISECONDS,io)).thenCompose(v->awaitUiFont(participant,projectId,generation,remaining-1));});
    }
    private CompletableFuture<Bridge.Reply> installArena(){
        if(!ready()||snapshot.playing())return CompletableFuture.failedFuture(new IOException("Arena unavailable during Play"));Bridge participant=bridge;
        long arenaProject=snapshot.project(),arenaGeneration=participant.latest().generation();
        CompletableFuture<Bridge.Reply> result=new CompletableFuture<>();
        participant.call(43,"arena").whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);result.completeExceptionally(error);return;}
            try{
                checkArenaContext(participant,arenaProject,arenaGeneration);
                var images=scripts.installArenaFiles();CompletableFuture<Bridge.Reply> imports=CompletableFuture.completedFuture(reply);
                for(Path image:images)imports=imports.thenCompose(r->{checkArenaContext(participant,arenaProject,arenaGeneration);return participant.call(18,Long.toUnsignedString(participant.latest().snapshot().assetRevision()),image.toString(),"FII_Arena/"+image.getFileName());});
                imports.thenCompose(r->awaitArenaAssets(participant,arenaProject,arenaGeneration,200)).thenCompose(r->{
                    CompletableFuture<Bridge.Reply> assigned=CompletableFuture.completedFuture(r);
                    for(var pair:List.of(new String[]{"Turret.png","Arena Player Turret"},new String[]{"Enemy.png","Arena Enemy"},new String[]{"Projectile.png","Arena Projectile"}))assigned=assigned.thenCompose(previous->{
                        checkArenaContext(participant,arenaProject,arenaGeneration);var current=participant.latest().snapshot();var asset=current.assets().stream().filter(a->a.path().equals("Content/FII_Arena/"+pair[0])).findFirst().orElseThrow();var prefab=current.documents().stream().filter(d->d.name().equals(pair[1])).findFirst().orElseThrow();
                        return participant.call(24,Long.toUnsignedString(current.assetRevision()),Long.toUnsignedString(prefab.id()),Long.toUnsignedString(asset.id()));
                    });return assigned;
                }).whenComplete((done,failed)->edt(()->{if(failed!=null){failure(failed);result.completeExceptionally(failed);}else {done.snapshot().documents().stream().filter(d->d.name().equals("FII Arena")).findFirst().ifPresent(this::openDocument);open("game.view");result.complete(done);}}));
            }catch(Exception failed){failure(failed);result.completeExceptionally(failed);}
        }));
        return result;
    }
    private void checkArenaContext(Bridge participant,long projectId,long generation){if(bridge!=participant||participant.latest()==null||participant.latest().generation()!=generation||participant.latest().snapshot().project()!=projectId)throw new CancellationException("Arena project changed");}
    private CompletableFuture<Bridge.Reply> awaitArenaAssets(Bridge participant,long projectId,long generation,int remaining){
        if(bridge!=participant||remaining==0)return CompletableFuture.failedFuture(new IOException("Arena import canceled or timed out"));
        checkArenaContext(participant,projectId,generation);
        return participant.call(26).thenCompose(reply->{
            if(List.of("Turret.png","Enemy.png","Projectile.png").stream().allMatch(name->reply.snapshot().assets().stream().anyMatch(a->a.path().equals("Content/FII_Arena/"+name)&&!a.cookedKey().isEmpty())))return CompletableFuture.completedFuture(reply);
            return CompletableFuture.runAsync(()->{},CompletableFuture.delayedExecutor(100,TimeUnit.MILLISECONDS,io)).thenCompose(ignored->awaitArenaAssets(participant,projectId,generation,remaining-1));
        });
    }
    private void command(int operation,String...args){if(!ready())return;bridge.call(operation,args).whenComplete((r,e)->{if(e!=null)edt(()->failure(e));});}

    private javax.swing.Timer runtimePoll;private boolean runtimePolling;
    private void startRuntimePolling(){
        if(runtimePoll!=null)return;
        // Display cadence only: opcode42 reads immutable state. It never sends a delta or Tick.
        runtimePoll=new javax.swing.Timer(100,event->{
            if(smoke||!ready()||runtimePolling||!supports("runtime-session"))return;
            runtimePoll.setDelay(bridge.latest().runtime().live()?100:500);
            runtimePolling=true;Bridge participant=bridge;
            participant.call(42).whenComplete((reply,error)->edt(()->{runtimePolling=false;if(bridge==participant&&error!=null&&service!=Bridge.Service.Error)documentFailure(error);}));
        });runtimePoll.start();com.intellij.openapi.util.Disposer.register(this,()->runtimePoll.stop());
    }
    private CompletableFuture<Bridge.Reply> runtimeCommand(long connection,long generation,long session,String action,String[] arguments){
        // Focus loss queues input-reset/blur before the clicked control. Loading is
        // transient, not a stale session; Bridge serializes and rechecks identity.
        if(!opened||closing||!pendingDocumentCloses.isEmpty()||bridge==null||snapshot==null||service==Bridge.Service.Error||service==Bridge.Service.Unavailable||bridge.latest()==null||!bridge.latest().capabilities().contains("runtime-session")||bridge.latest().runtime().connection()!=connection||bridge.latest().generation()!=generation)return CompletableFuture.failedFuture(new IOException("runtime.stale_view"));
        if(action.equals("play")&&!allowScriptExecution())return CompletableFuture.failedFuture(new IOException("script.execution_cancelled"));
        var args=new ArrayList<String>();args.add(action);args.add(Long.toUnsignedString(session));args.addAll(Arrays.asList(arguments));
        if(action.equals("play")){CompletableFuture<Void> flush=CompletableFuture.completedFuture(null);for(var ui:uiViews.values())flush=flush.thenCompose(v->ui.commitDrafts());return flush.thenCompose(v->bridge.runtimeCommand(connection,generation,args));}
        return bridge.runtimeCommand(connection,generation,args);
    }
    private void startAssetPolling(){
        if(assetPoll!=null)return;
        assetPoll=new javax.swing.Timer(500,event->{
            if(smoke||!ready()||assetPolling||!supports("asset-pipeline"))return;
            assetPolling=true;Bridge participant=bridge;
            participant.call(26).whenComplete((reply,error)->edt(()->{assetPolling=false;if(bridge==participant&&error!=null&&service!=Bridge.Service.Error)documentFailure(error);}));
        });assetPoll.start();com.intellij.openapi.util.Disposer.register(this,()->assetPoll.stop());
    }
    private void assetAction(String action,Long id){
        if(!supports("asset-pipeline"))return;
        if(action.startsWith("Search:")){assetQuery=action.substring(7);bridge.call(28,assetQuery).whenComplete((r,e)->{if(e!=null)edt(()->documentFailure(e));});return;}
        if(action.equals("Watch")){int choice=Messages.showYesNoCancelDialog(project,"Automatically reimport files changed inside this project's Content folder?","Watch Content","Enable","Disable","Cancel",Messages.getQuestionIcon());if(choice!=Messages.CANCEL)bridge.call(27,choice==Messages.YES?"1":"0");return;}
        var asset=snapshot.assets().stream().filter(a->a.id()==id).findFirst().orElse(null);if(asset==null){Messages.showInfoMessage(project,"Select an asset in Project Explorer first.","Asset command");return;}
        long generation=bridge.latest().generation(),revision=snapshot.revision(),assetRevision=snapshot.assetRevision();
        String token=Long.toUnsignedString(assetRevision),assetId=Long.toUnsignedString(id);int operation;String[] args;
        switch(action){
            case "Rename / Move","Duplicate"->{
                String suggested=asset.path().replaceFirst("^Content/","");
                if(action.equals("Duplicate")){
                    int dot=suggested.lastIndexOf('.');
                    if(dot>suggested.lastIndexOf('/'))suggested=suggested.substring(0,dot)+" Copy"+suggested.substring(dot);
                    else suggested+=" Copy";
                }
                String path=Messages.showInputDialog(project,"New path inside Content. The destination folder must already exist.",action,Messages.getQuestionIcon(),suggested,null);
                if(path==null)return;operation=action.equals("Duplicate")?21:20;args=new String[]{token,assetId,path};
            }
            case "Reimport"->{operation=19;args=new String[]{token,assetId};}
            case "Restore"->{operation=23;args=new String[]{token,assetId};}
            case "Delete"->{
                var incoming=snapshot.assetState().references().stream().filter(r->r.source()==id).toList();
                String names=incoming.stream().limit(20).map(r->snapshot.documents().stream().filter(d->d.id()==r.dependent()).findFirst().map(d->d.name()+" ["+Long.toUnsignedString(d.id())+"]").orElse(Long.toUnsignedString(r.dependent()))+" · "+r.origin()).collect(java.util.stream.Collectors.joining("\n"));
                String message="Stage delete "+asset.path()+"?\nIncoming references ("+incoming.size()+"):\n"+names+(incoming.size()>20?"\n...see Asset References for the remaining IDs":"")+"\nStable identities remain missing; Restore is available.";
                if(Messages.showYesNoDialog(project,message,"Delete asset",Messages.getWarningIcon())!=Messages.YES)return;operation=22;args=new String[]{token,assetId,incoming.isEmpty()?"0":"1"};
            }
            case "Assign to Prefab"->{var prefabs=snapshot.documents().stream().filter(d->d.kind()==1).toList();if(prefabs.isEmpty()){Messages.showInfoMessage(project,"Create a Prefab first.","Assign sprite");return;}String[] choices=prefabs.stream().map(d->d.name()+" ["+Long.toUnsignedString(d.id())+"]").toArray(String[]::new);JComboBox<String> picker=new JComboBox<>(choices);if(JOptionPane.showConfirmDialog(WindowManager.getInstance().getFrame(project),picker,"Assign Sprite",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;int choice=picker.getSelectedIndex();if(choice<0)return;operation=24;args=new String[]{token,Long.toUnsignedString(prefabs.get(choice).id()),assetId};}
            default->{return;}
        }
        bridge.callAt(generation,revision,operation,args).whenComplete((r,e)->edt(()->{if(e!=null)documentFailure(e);}));
    }
    private List<UiPanels.ExplorerItem> explorerClipboard=List.of();
    private boolean explorerCut,explorerBusy;
    private long explorerClipboardProject;
    private CompletableFuture<Bridge.Reply> explorerCall(int operation,String... args){var current=bridge.latest();return bridge.callAt(current.generation(),current.snapshot().revision(),operation,args);}
    private CompletableFuture<Bridge.Reply> explorerSettle(Bridge.Reply reply,int remaining){return explorerSettle(reply,remaining,(reply.snapshot().flags()&16)==0?0:reply.snapshot().assetState().events().stream().filter(e->e.kind()==0).mapToLong(Bridge.AssetEvent::job).max().orElse(0));}
    private CompletableFuture<Bridge.Reply> explorerSettle(Bridge.Reply reply,int remaining,long job){
        if(bridge==null||bridge.latest()==null||bridge.latest().generation()!=reply.generation()||bridge.latest().snapshot().project()!=reply.snapshot().project())return CompletableFuture.failedFuture(new IOException("Explorer operation cancelled: project changed"));
        if((reply.snapshot().flags()&16)==0){var failed=reply.snapshot().assetState().events().stream().filter(e->job!=0&&e.job()==job&&(e.kind()==3||e.kind()==5)).findFirst();return failed.isPresent()?CompletableFuture.failedFuture(new IOException(failed.get().diagnostic())):CompletableFuture.completedFuture(reply);}
        if(remaining==0)return CompletableFuture.failedFuture(new IOException("Asset operation timed out"));
        var result=new CompletableFuture<Bridge.Reply>();var timer=new javax.swing.Timer(25,e->{if(bridge==null){result.completeExceptionally(new IOException("Project closed"));return;}explorerCall(26).thenCompose(next->explorerSettle(next,remaining-1,job)).whenComplete((value,error)->{if(error!=null)result.completeExceptionally(error);else result.complete(value);});});timer.setRepeats(false);timer.start();return result;
    }
    private Path explorerFolder(String relative)throws IOException{
        Path root=Path.of(snapshot.path()).getParent().toRealPath(),path=root.resolve(relative).normalize();
        if(Path.of(relative).isAbsolute()||!path.startsWith(root))throw new IOException("Choose a project folder");
        for(var part:Path.of(relative))if(part.toString().startsWith("."))throw new IOException("Private destination");
        // Documents are logical names over ID-based storage. A visible namespace
        // (including the root) need not have a physical directory yet.
        boolean logical=relative.equals("Documents")||relative.startsWith("Documents/")&&bridge.latest().snapshot().documents().stream().anyMatch(d->("Documents/"+d.name()).startsWith(relative+"/"));
        if(!Files.exists(path)&&logical){Path ancestor=path.getParent();while(!Files.exists(ancestor))ancestor=ancestor.getParent();if(!ancestor.toRealPath().equals(ancestor))throw new IOException("Linked ancestor");Files.createDirectories(path);}
        if(!Files.isDirectory(path)||!path.toRealPath().equals(path))throw new IOException("Choose an existing project folder without links");return path;
    }
    private static String explorerLeaf(String path){return path.substring(path.lastIndexOf('/')+1);}
    private static String explorerParent(String path){int slash=path.lastIndexOf('/');return slash<0?"":path.substring(0,slash);}
    private String explorerUnique(String target,UiPanels.ExplorerItem item,boolean moving)throws IOException{
        String leaf=explorerLeaf(item.path()),candidate=target.isEmpty()?leaf:target+"/"+leaf;var current=bridge.latest().snapshot();Path root=Path.of(current.path()).getParent();
        for(int i=0;i<1000;++i){final String value=candidate;boolean exists=Files.exists(root.resolve(value))||item.kind().equals("document")&&current.documents().stream().anyMatch(d->("Documents/"+d.name()).equals(value))||item.kind().equals("folder")&&value.startsWith("Documents/")&&current.documents().stream().anyMatch(d->("Documents/"+d.name()).startsWith(value+"/"));
            if(!exists)return candidate;if(moving)throw new IOException("Destination already exists: "+candidate);
            int dot=leaf.lastIndexOf('.');String stem=dot>0?leaf.substring(0,dot):leaf,extension=dot>0?leaf.substring(dot):"";candidate=(target.isEmpty()?"":target+"/")+stem+" Copy"+(i==0?"":" "+(i+1))+extension;
        }throw new IOException("Too many duplicate names");
    }
    private CompletableFuture<Bridge.Reply> explorerEdit(UiPanels.ExplorerEdit edit){
        if(snapshot==null||snapshot.playing()||edit.generation()!=bridge.latest().generation()||edit.project()!=snapshot.project()||explorerBusy)return CompletableFuture.failedFuture(new IOException("Explorer is busy or project changed"));
        try{
            String action=edit.action(),target=edit.target();var items=edit.items();
            // Remove descendants of selected folders, preserving deterministic visible order.
            items=items.stream().filter(i->itemsContainNoParent(edit.items(),i)).toList();
            if(action.equals("copy")||action.equals("cut")){explorerClipboard=List.copyOf(items);explorerCut=action.equals("cut");explorerClipboardProject=snapshot.project();return CompletableFuture.completedFuture(bridge.latest());}
            if(action.startsWith("new:")){newDocument(Integer.parseInt(action.substring(4)),target);return CompletableFuture.completedFuture(bridge.latest());}
            if(action.equals("new-source")){scripts.newClass(target.isEmpty()?"Scripts":target);return CompletableFuture.completedFuture(bridge.latest());}
            if(action.equals("new-folder")){if(target.equals("Content")||target.startsWith("Content/"))newContentFolder(target.equals("Content")?"":target.substring(8));else scripts.createFolder(target);return CompletableFuture.completedFuture(bridge.latest());}
            if(action.equals("import")){importFolder=target.equals("Content")?"":target.substring(8);importPicker();return CompletableFuture.completedFuture(bridge.latest());}
            boolean moving=action.equals("drop")||action.equals("move")||action.equals("paste")&&explorerCut;
            if(action.equals("paste")){if(explorerClipboardProject!=snapshot.project()||explorerClipboard.isEmpty())return CompletableFuture.completedFuture(bridge.latest());items=explorerClipboard;}
            if(items.isEmpty())return CompletableFuture.completedFuture(bridge.latest());
            if(action.equals("delete")&&items.stream().anyMatch(i->i.kind().equals("document")&&i.id()==snapshot.entry()))throw new IOException("Entry Scene is protected");
            if(action.equals("delete")&&Messages.showYesNoDialog(project,"Delete "+items.size()+" selected item(s)? References and protected roots are validated by their owning service.","Delete",Messages.getWarningIcon())!=Messages.YES)return CompletableFuture.completedFuture(bridge.latest());
            if(action.equals("rename")&&target.isEmpty()){target=Messages.showInputDialog(project,"New name", "Rename",Messages.getQuestionIcon(),explorerLeaf(items.getFirst().path()),null);if(target==null)return CompletableFuture.completedFuture(bridge.latest());}
            if(action.equals("move")&&target.isEmpty()){target=Messages.showInputDialog(project,"Existing destination folder relative to project", "Move",Messages.getQuestionIcon(),explorerParent(items.getFirst().path()),null);if(target==null)return CompletableFuture.completedFuture(bridge.latest());}
            if(!action.equals("rename"))target=target.replace('\\','/');
            if(!action.equals("delete")&&!action.equals("rename")){
                if(target.isEmpty()){String kind=items.getFirst().kind();target=kind.equals("document")?"Documents":kind.equals("asset")?"Content":kind.equals("source")?"Scripts":"";}
                explorerFolder(target);
            }
            final String destination=target;final boolean move=moving;final String command=action;
            explorerBusy=true;CompletableFuture<Bridge.Reply> future=saveProject();
            for(var item:items){future=future.thenComposeAsync(reply->{try{
                if(reply.generation()!=edit.generation()||reply.snapshot().project()!=edit.project())throw new IOException("Project changed");
                return explorerOne(command,item,destination,move).thenCompose(value->explorerSettle(value,800));
            }catch(Exception error){return CompletableFuture.failedFuture(error);}},this::edt);}
            return future.whenComplete((reply,error)->edt(()->{explorerBusy=false;if(bridge==null||bridge.latest().generation()!=edit.generation()||bridge.latest().snapshot().project()!=edit.project())return;if(error!=null){documentFailure(error);return;}if(command.equals("paste")&&move)explorerClipboard=List.of();com.intellij.openapi.vfs.LocalFileSystem.getInstance().refresh(false);scripts.refresh();
                for(VirtualFile file:new ArrayList<>(documents.values())){var key=file.getUserData(PanelEditorProvider.DOCUMENT);if(key!=null&&reply.snapshot().documents().stream().noneMatch(d->d.id()==key.id()))((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).closeFile(file,true,true);}
            }));
        }catch(Exception error){explorerBusy=false;documentFailure(error);return CompletableFuture.failedFuture(error);}
    }
    private static boolean itemsContainNoParent(List<UiPanels.ExplorerItem> items,UiPanels.ExplorerItem child){return items.stream().noneMatch(parent->parent!=child&&parent.kind().equals("folder")&&child.path().startsWith(parent.path()+"/"));}
    private CompletableFuture<Bridge.Reply> explorerOne(String action,UiPanels.ExplorerItem item,String target,boolean moving)throws Exception{
        boolean deleting=action.equals("delete"),rename=action.equals("rename");
        String source=item.path(),destination="";Path root=Path.of(snapshot.path()).getParent().toRealPath();
        if(!deleting){
            if(rename){if(target.isBlank()||target.startsWith(".")||target.chars().anyMatch(c->"\\/:*?\"<>|".indexOf(c)>=0))throw new IOException("Use a single public name");destination=explorerParent(source)+"/"+target;moving=true;}
            else{String mount=item.kind().equals("document")?"Documents":item.kind().equals("asset")?"Content":item.kind().equals("source")?"Scripts":"";
                if(!mount.isEmpty()&&!target.equals(mount)&&!target.startsWith(mount+"/"))throw new IOException("Keep items in their owning "+mount+" mount");
                if(moving&&explorerParent(source).equals(target))return CompletableFuture.completedFuture(bridge.latest());destination=explorerUnique(target,item,moving);}
        }
        final String dest=destination;
        if(item.kind().equals("document")){
            if(deleting){if(item.id()==snapshot.entry())throw new IOException("Entry Scene is protected");return explorerCall(35,"delete",Long.toUnsignedString(item.id()));}
            String name=dest.substring(10);if(moving)return explorerCall(5,Long.toUnsignedString(item.id()),name);
            return explorerCall(35,"duplicate",Long.toUnsignedString(item.id()),name);
        }
        if(item.kind().equals("asset")){
            String token=Long.toUnsignedString(bridge.latest().snapshot().assetRevision()),id=Long.toUnsignedString(item.id());
            if(deleting)return explorerCall(22,token,id,"1");return explorerCall(moving?20:21,token,id,dest.substring(8));
        }
        if(item.kind().equals("source")){scripts.transferSource(source,dest,deleting,moving);return CompletableFuture.completedFuture(bridge.latest());}
        if(!source.contains("/"))throw new IOException("Fixed roots are protected");
        if(source.startsWith("Content/")||source.startsWith("Documents/")){
            if(deleting||moving)return explorerCall(37,"edit",source,dest);
            return explorerCopyFolder(item,dest);
        }
        if(deleting||moving)scripts.editFolder(deleting?"delete":"move",source,dest);else scripts.copyFolder(source,dest);
        return CompletableFuture.completedFuture(bridge.latest());
    }
    private CompletableFuture<Bridge.Reply> explorerCopyFolder(UiPanels.ExplorerItem item,String destination)throws Exception{
        String source=item.path();Path root=Path.of(snapshot.path()).getParent().toRealPath(),from=explorerFolder(source),to=root.resolve(destination);
        if(to.startsWith(from)||Files.exists(to))throw new IOException("Invalid folder copy destination");
        if(source.startsWith("Content/")&&!destination.startsWith("Content/")||source.startsWith("Documents/")&&!destination.startsWith("Documents/"))throw new IOException("Folder must stay in its owning mount");
        var current=bridge.latest().snapshot();if(source.startsWith("Content/")&&current.assetState().totalAssets()>current.assets().size())throw new IOException("Folder copy exceeds current asset page; copy smaller folders or move the folder");
        var assets=current.assets().stream().filter(a->!a.trashed()&&a.path().startsWith(source+"/")).toList();var assetPaths=assets.stream().map(Bridge.Asset::path).collect(java.util.stream.Collectors.toSet());
        // Copy unindexed user bytes too; native asset commands own indexed identities.
        try(var entries=Files.walk(from)){for(var iterator=entries.iterator();iterator.hasNext();){Path entry=iterator.next();if(!entry.toRealPath().equals(entry)||Files.isSymbolicLink(entry))throw new IOException("Linked folder contents");Path output=to.resolve(from.relativize(entry));if(Files.isDirectory(entry))Files.createDirectory(output);else if(!assetPaths.contains(root.relativize(entry).toString().replace('\\','/')))Files.copy(entry,output);}}
        CompletableFuture<Bridge.Reply> future=CompletableFuture.completedFuture(bridge.latest());
        if(source.startsWith("Documents/"))for(var doc:current.documents())if(("Documents/"+doc.name()).startsWith(source+"/")){String name=destination.substring(10)+doc.name().substring(source.length()-10);future=future.thenComposeAsync(reply->explorerCall(35,"duplicate",Long.toUnsignedString(doc.id()),name),this::edt);}
        for(var asset:assets){String path=destination.substring(8)+asset.path().substring(source.length());future=future.thenComposeAsync(reply->explorerCall(21,Long.toUnsignedString(reply.snapshot().assetRevision()),Long.toUnsignedString(asset.id()),path).thenCompose(next->explorerSettle(next,800)),this::edt);}
        return future;
    }

    private void folderAction(String action,String source){
        if(snapshot==null||snapshot.storage()!=2||snapshot.playing())return;
        try{
            Path path=Path.of(source),parent=path.getParent();String leaf=path.getFileName().toString(),destination="";
            if(action.equals("delete")){if(Messages.showYesNoDialog(project,"Delete folder "+source+" and its contents? Bytes are retained in private trash. References may become Missing; deleting the entry Scene or referenced Documents is rejected.","Delete Folder",Messages.getWarningIcon())!=Messages.YES)return;}
            else if(action.equals("rename")){
                String name=Messages.showInputDialog(project,"New folder name", "Rename Folder",Messages.getQuestionIcon(),leaf,null);if(name==null)return;
                if(name.isBlank()||name.startsWith(".")||name.chars().anyMatch(c->"\\/:*?\"<>|".indexOf(c)>=0))throw new IOException("Use a single public folder name");destination=(parent==null?Path.of(name):parent.resolve(name)).toString().replace('\\','/');
            }else{
                String mount=source.startsWith("Content/")?"Content":source.startsWith("Documents/")?"Documents":source.startsWith("Scripts/")?"Scripts":"";
                String target=Messages.showInputDialog(project,"Existing destination parent relative to project ("+mount+"; empty = project root)","Move Folder",Messages.getQuestionIcon(),parent==null?"":parent.toString(),null);if(target==null)return;
                if(Path.of(target).isAbsolute())throw new IOException("Use a project-relative parent");destination=Path.of(target).resolve(leaf).toString().replace('\\','/');
            }
            String target=destination;
            if(!source.startsWith("Content/")&&!source.startsWith("Documents/")){scripts.editFolder(action,source,target);return;}
            saveProject().thenCompose(saved->bridge.callAt(saved.generation(),saved.snapshot().revision(),37,"edit",source,target)).whenComplete((reply,error)->edt(()->{
                if(error!=null){documentFailure(error);return;}
                com.intellij.openapi.vfs.LocalFileSystem.getInstance().refresh(false);scripts.refresh();
                for(VirtualFile file:new ArrayList<>(documents.values())){var key=file.getUserData(PanelEditorProvider.DOCUMENT);if(key!=null&&reply.snapshot().documents().stream().noneMatch(d->d.id()==key.id()))((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).closeFile(file,true,true);}
            }));
        }catch(Exception error){documentFailure(error);}
    }
    private void newContentFolder(String parent){
        if(!supports("content-folders")||snapshot.storage()!=2||snapshot.playing())return;
        Bridge participant=bridge;
        long generation=participant.latest().generation();
        String name=Messages.showInputDialog(project,"Folder name","New Content Folder",Messages.getQuestionIcon());
        if(name==null)return;
        if(name.isBlank()||name.contains("/")){
            Messages.showErrorDialog(project,"Enter a single folder name.","New Content Folder");
            return;
        }
        String path=parent.isEmpty()?name:parent+"/"+name;
        var current=participant.latest();
        if(bridge!=participant||current.generation()!=generation)return;
        participant.callAt(generation,current.snapshot().revision(),37,path)
            .whenComplete((reply,error)->{if(error!=null)edt(()->documentFailure(error));});
    }
    private void importPicker(){
        // Platform owns modal/focus state and chooses a supported picker for the
        // runtime (its own dialog on standard OpenJDK, native chooser on JBR).
        // A raw AWT FileDialog bypasses that state in an IntelliJ application.
        if(!supports("asset-pipeline")||snapshot.storage()!=2||snapshot.playing()||pickerImport!=null)return;
        Bridge participant=bridge;
        long generation=participant.latest().generation();
        FileChooserDescriptor descriptor=new FileChooserDescriptor(true,false,false,false,false,true)
            .withTitle("Import PNG / WebP / PCM WAV / TTF / OTF").withFileFilter(file->{if(file.isDirectory())return true;String ext=file.getExtension();return ext!=null&&Set.of("png","webp","wav","ttf","otf").contains(ext.toLowerCase(Locale.ROOT));});
        Window active=KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        Component pickerParent=active==null?WindowManager.getInstance().getFrame(project):active;
        FileChooser.chooseFiles(descriptor,project,pickerParent,null,files->{
            if(files.isEmpty()||bridge!=participant||participant.latest().generation()!=generation)return;
            String destination=Messages.showInputDialog(project,"Destination under Content. Missing folders will be created (empty = Content root).","Import Files",Messages.getQuestionIcon(),importFolder,null);
            if(destination==null||pickerImport!=null)return;
            importFolder=destination;
            var batch=new PickerImport(participant,generation,List.copyOf(files),destination);
            pickerImport=batch;
            if(destination.isBlank())submitImport(batch,0);
            else{
                var current=participant.latest();
                participant.callAt(generation,current.snapshot().revision(),37,destination).whenComplete((reply,error)->edt(()->{
                    if(pickerImport!=batch)return;
                    if(error!=null){pickerImport=null;documentFailure(error);}
                    else submitImport(batch,0);
                }));
            }
        });
    }
    private void submitImport(PickerImport batch,int index){
        if(pickerImport!=batch)return;
        if(index==batch.files().size()||bridge!=batch.participant()||service==Bridge.Service.Error||
            bridge.latest().generation()!=batch.generation()){
            pickerImport=null;
            return;
        }
        VirtualFile file=batch.files().get(index);
        String prefix=batch.folder().isBlank()?"":batch.folder()+"/";
        queueImport(batch.participant(),batch.generation(),file.getPath(),prefix+file.getName())
            .whenComplete((ignored,error)->edt(()->submitImport(batch,index+1)));
    }
    private void cancelImports(){
        pickerImport=null;
        Bridge participant=bridge;
        var current=participant==null?null:participant.latest();
        if(!opened||closing||service==Bridge.Service.Error||current==null||!current.capabilities().contains("asset-pipeline"))return;
        // Both this action and batch submission run on the EDT. This request follows
        // the last submitted import and no remaining picker items can follow it.
        participant.callAt(current.generation(),0,25).whenComplete((reply,error)->edt(()->{
            if(bridge!=participant)return;
            if(error!=null)documentFailure(error);
            else tools.log("Import cancellation requested. Published assets are kept.");
        }));
    }
    private CompletableFuture<Void> queueImport(Bridge participant,long generation,String source,String destination){
        var latest=participant.latest();
        if(latest==null||latest.snapshot()==null||latest.generation()!=generation)return CompletableFuture.completedFuture(null);
        var current=latest.snapshot();
        return participant.callAt(generation,current.revision(),18,Long.toUnsignedString(current.assetRevision()),source,destination)
            .handle((reply,error)->null);
    }
    private AnAction action(String label,Runnable run,java.util.function.BooleanSupplier enabled){
        return new AnAction(label){
            {getTemplatePresentation().putClientProperty(com.intellij.openapi.actionSystem.ex.ActionUtil.SHOW_TEXT_IN_TOOLBAR,true);}
            public ActionUpdateThread getActionUpdateThread(){return ActionUpdateThread.EDT;}
            public void update(AnActionEvent event){event.getPresentation().setEnabled(enabled.getAsBoolean());}
            public void actionPerformed(AnActionEvent event){run.run();}
        };
    }
    private void installActions(){
        menu=new DefaultActionGroup("Epidemic",true);Map<String,DefaultActionGroup> sub=new LinkedHashMap<>();
        for(String name:List.of("File","Edit","View","Project","Assets","GameObject","Graph","Build","Tools","Window","Help")){DefaultActionGroup group=new DefaultActionGroup(name,true);menu.add(group);sub.put(name,group);}
        lifecycleFeature=features.add("project.lifecycle","Project commands","F0","Native Workspace lifecycle",true);
        playFeature=features.add("play.session","Play / Stop","F0","Native isolated session lifecycle; Game View integration remains planned",true);
        saveAction=action("Save",()->saveProject().whenComplete((r,e)->{if(e!=null)edt(()->documentFailure(e));}),()->opened&&!closing&&service!=Bridge.Service.Error);
        saveAllAction=action("Save All",()->saveProject().whenComplete((r,e)->{if(e!=null)edt(()->documentFailure(e));}),()->opened&&!closing&&service!=Bridge.Service.Error);
        undoAction=action("Undo",()->command(7),()->ready()&&snapshot.canUndo()&&!editableTextFocus());
        redoAction=action("Redo",()->command(8),()->ready()&&snapshot.canRedo()&&!editableTextFocus());
        playAction=action("Play",()->playback(true),()->playbackAvailable("play")&&playbackAvailable("stop")&&!snapshot.playing());
        stopAction=action("Stop",()->playback(false),()->playbackAvailable("stop")&&snapshot.playing());
        playToggleAction=action("Play / Stop",this::togglePlayback,()->playbackAvailable("play")&&playbackAvailable("stop"));
        playAction.getTemplatePresentation().setDescription("Start the native Runtime session and live Game View.");
        sub.get("File").add(saveAction);sub.get("File").add(saveAllAction);sub.get("File").add(action("Clone Saved Project…",this::cloneProject,this::canClone));sub.get("File").add(action("Close Project",()->close(false),()->opened));
        for(int kind=0;kind<3;kind++){
            final int type=kind;sub.get("File").add(action("New "+new String[]{"Scene","Prefab","Graph"}[kind]+"…",()->newDocument(type),()->supports("create-document")&&!snapshot.playing()));
        }
        sub.get("File").add(action("New C# Class…",()->{open("code.space");scripts.newClass();},()->opened));
        sub.get("File").add(action("Open C# / Open With…",()->{open("code.space");scripts.choose();},()->opened));
        sub.get("Build").add(action("Build & Register C#…",scripts::build,()->ready()&&!snapshot.playing()));
        sub.get("Project").add(action("Create F-II Arena Sample",this::installArena,()->ready()&&snapshot.storage()==2&&!snapshot.playing()));
        sub.get("Project").add(action("Create Game UI Starter",this::installUiStarter,()->supports("game-ui-authoring")&&!snapshot.playing()));
        sub.get("Build").add(action("Cancel C# Build",scripts::cancel,()->opened));
        sub.get("Tools").add(action("Code Space Preferences…",scripts::preferences,()->opened));
        sub.get("Edit").add(undoAction);sub.get("Edit").add(redoAction);
        sub.get("Edit").add(action("Rename selected document…",this::renameDocument,()->supports("rename-document")&&!snapshot.playing()&&snapshot.documents().stream().anyMatch(d->d.id()==snapshot.selection().document())));
        for(Catalog.Panel panel:catalog.panels())sub.get("View").add(action(panel.label(),()->open(panel.id()),()->opened));
        sub.get("Project").add(action("Project Settings",()->open("settings.project"),()->opened));sub.get("Project").add(action("Reconnect native backend",this::reconnect,()->opened&&service==Bridge.Service.Error));
        sub.get("Project").addSeparator();sub.get("Project").add(playAction);sub.get("Project").add(stopAction);
        sub.get("Assets").add(action("Import…",this::importPicker,()->supports("asset-pipeline")&&snapshot.storage()==2&&!snapshot.playing()&&pickerImport==null));
        sub.get("Assets").add(action("Watch Content…",()->assetAction("Watch",0L),()->supports("asset-pipeline")&&snapshot.storage()==2));
        sub.get("Assets").add(action("Cancel native imports",this::cancelImports,()->opened&&service!=Bridge.Service.Error));
        for(String group:List.of("GameObject","Graph","Build"))sub.get(group).add(action("Backend planned for "+(group.equals("Graph")?"F3":group.equals("Build")?"F9":"F2"),()->{},()->false));
        sub.get("Tools").add(action("UI Gallery",()->open("settings.editor"),()->opened));sub.get("Tools").add(action("Type Registry",()->open("type.registry"),()->opened));sub.get("Tools").add(action("Find Panel…",this::palette,()->opened));
        sub.get("Window").add(action("Move Inspector to Windows window",()->primary.setType(ToolWindowType.WINDOWED,()->primary.show(null)),()->opened));
        sub.get("Window").add(action("Dock Inspector",()->primary.setType(ToolWindowType.DOCKED,()->primary.show(null)),()->opened));
        sub.get("Window").add(action("Save panel layout",this::savePanels,()->opened));sub.get("Window").add(action("Restore panel layout",this::restorePanels,()->opened));
        sub.get("Window").add(action("Reset panel layout",this::resetPanels,()->opened));
        sub.get("Help").add(action("About Epidemic UI",()->Messages.showInfoMessage(project,"JetBrains IntelliJ Platform 253.31033.145\nNative C++ Workspace / versioned IPC\nToolWindowManager and FileEditorProvider own docking.\nUnwired future features remain disabled.","Epidemic Editor"),()->true));
        ActionManager actions=ActionManager.getInstance();actions.registerAction("Epidemic.MainMenu",menu,PluginId.getId(Boolean.getBoolean("epidemic.ui.standalone")?"com.intellij":"epidemic.editor.platform"));
        DefaultActionGroup mainMenu=(DefaultActionGroup)actions.getAction("MainMenu");
        if(Boolean.getBoolean("epidemic.ui.standalone")){
            mainMenu.removeAll();mainMenu.addAll(menu.getChildren(actions));
            var center=(DefaultActionGroup)actions.getAction("MainToolbarCenter");
            if(center!=null){
                center.removeAll();
                for(var button:List.of(saveAction,undoAction,redoAction,playAction,stopAction,
                    action("Jobs",()->open("background.jobs"),()->opened),
                    action("Find Panel",this::palette,()->opened)))center.add(button);
            }
            removeToolbarAction(actions,"MainToolbarLeft","main.toolbar.Project");
            removeToolbarAction(actions,"MainToolbarRight","NewUiRunWidget");
            removeToolbarAction(actions,"MainToolbarRight","ExecutionTargetsToolbarGroup");
            later(100,this::installWindowControls);
            com.intellij.ide.ui.UISettings.getInstance().fireUISettingsChanged();
        }
        else mainMenu.add(menu);
        registerWorkspaceShortcuts(WindowManager.getInstance().getFrame(project).getRootPane());
        for(Content content:contents.values())registerWorkspaceShortcuts(content.getComponent());
    }
    private JPanel windowControls;
    private static com.intellij.openapi.wm.impl.customFrameDecorations.header.CustomHeader frameHeader(Container parent){
        for(var child:parent.getComponents()){
            if(child instanceof com.intellij.openapi.wm.impl.customFrameDecorations.header.CustomHeader header)return header;
            if(child instanceof Container container){var header=frameHeader(container);if(header!=null)return header;}
        }return null;
    }
    private void installWindowControls(){
        JFrame frame=WindowManager.getInstance().getFrame(project);if(frame==null||windowControls!=null)return;
        var header=frameHeader(frame.getRootPane());if(header==null)return;
        var layer=frame.getLayeredPane();windowControls=new JPanel(new GridLayout(1,3));windowControls.setName("epidemic.window.controls");
        windowControls.setBackground(header.getBackground());
        windowControls.add(windowControl("Minimize",0));windowControls.add(windowControl("Maximize / Restore",1));windowControls.add(windowControl("Close Window",2));
        layer.add(windowControls,JLayeredPane.PALETTE_LAYER);
        Runnable place=()->{
            var origin=SwingUtilities.convertPoint(header,0,0,layer);var insets=layer.getInsets();
            int width=com.intellij.util.ui.JBUI.scale(138);
            windowControls.setBounds(Math.max(0,layer.getWidth()-insets.right-width),origin.y,width,header.getHeight());windowControls.revalidate();windowControls.repaint();
        };
        ComponentAdapter resize=new ComponentAdapter(){public void componentResized(ComponentEvent e){place.run();}public void componentShown(ComponentEvent e){place.run();}};
        layer.addComponentListener(resize);header.addComponentListener(resize);place.run();
        com.intellij.openapi.util.Disposer.register(this,()->{layer.removeComponentListener(resize);header.removeComponentListener(resize);layer.remove(windowControls);});
    }
    private JButton windowControl(String text,int kind){
        javax.swing.Icon icon=new javax.swing.Icon(){public int getIconWidth(){return 16;}public int getIconHeight(){return 16;}public void paintIcon(Component c,Graphics g,int x,int y){g.setColor(c.getForeground());if(kind==0)g.drawLine(x+3,y+11,x+12,y+11);else if(kind==1)g.drawRect(x+3,y+3,9,9);else{g.drawLine(x+3,y+3,x+12,y+12);g.drawLine(x+12,y+3,x+3,y+12);}}};
        JButton button=new JButton(icon);button.setName("window."+kind);button.setToolTipText(text);button.getAccessibleContext().setAccessibleName(text);button.setFocusable(false);button.setBorderPainted(false);button.setContentAreaFilled(false);
        button.addActionListener(e->{var frame=WindowManager.getInstance().getFrame(project);if(frame==null)return;
            if(kind==0)frame.setExtendedState(frame.getExtendedState()|Frame.ICONIFIED);
            else if(kind==1)frame.setExtendedState((frame.getExtendedState()&Frame.MAXIMIZED_BOTH)!=0?Frame.NORMAL:Frame.MAXIMIZED_BOTH);
            else frame.dispatchEvent(new WindowEvent(frame,WindowEvent.WINDOW_CLOSING));
        });return button;
    }
    private static void removeToolbarAction(ActionManager manager,String groupId,String actionId){
        var action=manager.getAction(actionId);
        if(action!=null&&manager.getAction(groupId) instanceof DefaultActionGroup group)
            group.remove(action,manager);
    }
    private static boolean editableTextFocus(){
        return com.intellij.ide.DataManager.getInstance().getDataContext(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()).getData(CommonDataKeys.EDITOR)!=null || KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof javax.swing.text.JTextComponent text&&text.isEditable();
    }
    void sourceShortcuts(JComponent target,Disposable lifetime){
        saveAction.registerCustomShortcutSet(CustomShortcutSet.fromString("control S"),target,lifetime);
        saveAllAction.registerCustomShortcutSet(CustomShortcutSet.fromString("control shift S"),target,lifetime);
        var actions=ActionManager.getInstance();
        if(actions.getAction("$Redo")!=null)com.intellij.openapi.actionSystem.ex.ActionUtil.wrap(actions.getAction("$Redo")).registerCustomShortcutSet(CustomShortcutSet.fromString("control Y","control shift Z"),target,lifetime);
        if(actions.getAction("EditorDeleteLine")!=null)com.intellij.openapi.actionSystem.ex.ActionUtil.wrap(actions.getAction("EditorDeleteLine")).registerCustomShortcutSet(CustomShortcutSet.fromString("control DELETE"),target,lifetime);
    }
    private void registerWorkspaceShortcuts(JComponent target){
        if(target.getClientProperty("epidemic.shortcuts")!=null)return;
        Disposable lifetime=com.intellij.openapi.util.Disposer.newDisposable("Epidemic workspace shortcuts");
        com.intellij.openapi.util.Disposer.register(this,lifetime);
        target.putClientProperty("epidemic.shortcuts",lifetime);
        saveAction.registerCustomShortcutSet(CustomShortcutSet.fromString("control S"),target,lifetime);
        saveAllAction.registerCustomShortcutSet(CustomShortcutSet.fromString("control shift S"),target,lifetime);
        undoAction.registerCustomShortcutSet(CustomShortcutSet.fromString("control Z"),target,lifetime);
        redoAction.registerCustomShortcutSet(CustomShortcutSet.fromString("control Y","control shift Z"),target,lifetime);
        playToggleAction.registerCustomShortcutSet(CustomShortcutSet.fromString("F8"),target,lifetime);
    }
    private void palette(){String[] labels=catalog.panels().stream().map(Catalog.Panel::label).toArray(String[]::new);Object chosen=JOptionPane.showInputDialog(WindowManager.getInstance().getFrame(project),"Panel","Find Panel",JOptionPane.PLAIN_MESSAGE,null,labels,labels[0]);if(chosen!=null)catalog.panels().stream().filter(p->p.label().equals(chosen)).findFirst().ifPresent(p->open(p.id()));}
    private void resetPanels(){for(ToolWindow window:List.of(navigation,primary,secondary,bottom))window.setType(ToolWindowType.DOCKED,null);navigation.setAnchor(ToolWindowAnchor.LEFT,null);primary.setAnchor(ToolWindowAnchor.RIGHT,null);secondary.setAnchor(ToolWindowAnchor.RIGHT,null);secondary.setSplitMode(true,null);bottom.setAnchor(ToolWindowAnchor.BOTTOM,null);context="";context(Catalog.context(selectedPanel));navigation.show(null);primary.show(null);secondary.show(null);}
    private CompletableFuture<Void> savePanels(){Properties prefs=new Properties();prefs.setProperty("version","1");prefs.setProperty("selected",selectedPanel);prefs.setProperty("documents",String.join(",",documents.keySet()));for(var entry:groups.entrySet()){ToolWindow tool=entry.getValue();prefs.setProperty(entry.getKey()+".type",tool.getType().toString());prefs.setProperty(entry.getKey()+".anchor",tool.getAnchor().toString());prefs.setProperty(entry.getKey()+".split",Boolean.toString(tool.isSplitMode()));}
        return CompletableFuture.runAsync(()->{try{Files.createDirectories(profile);Path staging=Files.createTempFile(profile,"panels-",".tmp");try(Writer writer=Files.newBufferedWriter(staging)){prefs.store(writer,"Epidemic panel IDs; detailed editor split/window geometry is owned/persisted by IntelliJ in its SDK container");}try{Files.move(staging,profile.resolve("platform-panels.properties"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(staging,profile.resolve("platform-panels.properties"),StandardCopyOption.REPLACE_EXISTING);}}catch(IOException e){throw new UncheckedIOException(e);}},io).whenComplete((v,e)->{if(e!=null)edt(()->failure(e));});}
    private void restorePanels(){CompletableFuture.supplyAsync(()->{Properties prefs=new Properties();try(Reader reader=Files.newBufferedReader(profile.resolve("platform-panels.properties"))){prefs.load(reader);if(!prefs.getProperty("version","").equals("1"))throw new IOException("Unknown panel preference version");return prefs;}catch(IOException e){throw new UncheckedIOException(e);}},io).whenComplete((prefs,error)->edt(()->{if(error!=null){failure(error);return;}try{for(String id:prefs.getProperty("documents","").split(","))if(catalog.contains(id))open(id);for(var entry:groups.entrySet()){ToolWindow tool=entry.getValue();String key=entry.getKey();tool.setType(ToolWindowType.valueOf(prefs.getProperty(key+".type","DOCKED")),null);tool.setAnchor(ToolWindowAnchor.fromText(prefs.getProperty(key+".anchor",tool.getAnchor().toString())),null);tool.setSplitMode(Boolean.parseBoolean(prefs.getProperty(key+".split","false")),null);}String selected=prefs.getProperty("selected","scene.editor");if(catalog.contains(selected))open(selected);}catch(Exception e){failure(e);resetPanels();}}));}
    private void reconnect(){String path=snapshot.path();reconnectSelection=snapshot.selection();pendingSelection=null;selecting=false;Bridge old=bridge;bridge=null;if(old!=null)old.close();service=Bridge.Service.Unavailable;opened=false;connect(2,path);}
    private void close(boolean exit){
        if(closing)return;
        if(activeSave!=null&&!activeSave.isDone()&&service!=Bridge.Service.Error){activeSave.whenComplete((reply,error)->{if(error==null)edt(()->close(exit));});return;}
        if(service==Bridge.Service.Loading||!pendingDocumentCloses.isEmpty()){if(readyActions.size()<32)readyActions.addLast(()->close(exit));return;}
        if(!scripts.closeSources())return;
        if(service==Bridge.Service.Error){
            if(Messages.showYesNoDialog(project,"The backend is disconnected. Unsaved native edits cannot be saved. Close this session and keep the last committed project?","Disconnected Project",Messages.getWarningIcon())!=Messages.YES){return;}
            if(bridge!=null)bridge.close();bridge=null;closedUi(exit);return;
        }
        boolean discard=false;
        if(snapshot!=null&&snapshot.dirty()){
            int answer=Messages.showYesNoCancelDialog(project,"Save project changes before closing?","Epidemic Project","Save","Discard","Cancel",Messages.getQuestionIcon());
            if(answer==Messages.CANCEL){return;}
            if(answer==Messages.YES){saveProject().whenComplete((r,e)->edt(()->{if(e!=null)documentFailure(e);else close(exit);}));return;}
            discard=true;
        }
        closing=true;
        bridge.call(10,discard?new String[]{"discard"}:new String[0]).whenComplete((reply,error)->edt(()->{
            closing=false;if(error!=null){failure(error);return;}closedUi(exit);
        }));
    }
    private void closedUi(boolean exit){scripts.cancel();opened=false;snapshot=null;pickerImport=null;loggedContentRevision=0;pendingSelection=null;selecting=false;readyActions.clear();pendingDocumentCloses.clear();if(tools!=null){tools.refresh(null);tools.sessionState(0,false);}var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);for(VirtualFile file:documents.values())manager.closeFile(file,true,true);documents.clear();for(ToolWindow tool:groups.values())tool.hide(null);if(exit)finish();else{WindowManager.getInstance().getFrame(project).setVisible(false);launcher();}}
    private void exit(){if(opened){close(true);return;}finish();}
    private void finish(){if(bridge==null){exitApplication();return;}bridge.shutdown().whenComplete((v,e)->edt(()->{if(e!=null){failure(e);return;}if(smoke)require(NativeViewport.metrics()[0]==0,"Project close leaked native surfaces");record("PASS Platform native shutdown; surfaces="+NativeViewport.metrics()[0]);exitApplication();}));}
    private void exitApplication(){
        if(smoke){
            int errors=com.intellij.diagnostic.MessagePool.getInstance().getFatalErrors(true,true).size();
            if(errors>0){record("FAIL Platform smoke: "+errors+" fatal Platform diagnostics; see idea.log");ApplicationManager.getApplication().exit(true,true,false,1);return;}
            record("PASS Platform smoke: no fatal Platform diagnostics");
        }
        ApplicationManager.getApplication().exit(true,true,false);
    }
    private void failure(Throwable error){while(error.getCause()!=null)error=error.getCause();record("ERROR "+error);if(launcherStatus!=null)launcherStatus.setText(error.getMessage());if(tools!=null)tools.log(error.toString());if(smoke){record("FAIL Platform smoke");ApplicationManager.getApplication().exit(true,true,false,1);}}
    private static void require(boolean result,String message){if(!result)throw new IllegalStateException(message);}
    private void later(int milliseconds,Runnable action){javax.swing.Timer timer=new javax.swing.Timer(milliseconds,event->edt(action));timer.setRepeats(false);timer.start();}
    private NativeViewport viewport(){for(DocumentView view:views)for(NativeViewport nativeView:view.reader().nativeViews().values())if(nativeView.isShowing())return nativeView;return null;}
    private void capture(String name){try{JFrame frame=WindowManager.getInstance().getFrame(project);BufferedImage image=new BufferedImage(frame.getWidth(),frame.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D graphics=image.createGraphics();frame.printAll(graphics);NativeViewport viewport=viewport();if(viewport!=null){Path gpu=output.resolve(name+"-gpu.png");viewport.captureTo(gpu.toString());Point point=SwingUtilities.convertPoint(viewport,0,0,frame);graphics.drawImage(ImageIO.read(gpu.toFile()),point.x,point.y,viewport.getWidth(),viewport.getHeight(),null);}graphics.dispose();ImageIO.write(image,"png",output.resolve(name+".png").toFile());record("INFO own-window diagnostic print/GPU capture="+name+".png");}catch(IOException e){throw new UncheckedIOException(e);}}
    private void verify(){
        context("Scene");later(200,()->{
            JFrame frame=WindowManager.getInstance().getFrame(project);
            Rectangle left=navigation.getComponent().getBounds(),right=primary.getComponent().getBounds(),lower=secondary.getComponent().getBounds();
            context("Graph");later(200,()->{
                require(left.equals(navigation.getComponent().getBounds())&&right.equals(primary.getComponent().getBounds())&&lower.equals(secondary.getComponent().getBounds()),"Context changed user docking bounds");
                var inspector=tools.view("graph.inspector");var size=inspector.getSize();
                inspector.setSize(220,500);layout(inspector);
                for(String id:List.of("graph.open-source","graph.jump-reference","graph.find-references","graph.apply")){
                    var button=named(inspector,id);require(button!=null,"Missing Inspector action "+id);
                    var viewport=(JViewport)SwingUtilities.getAncestorOfClass(JViewport.class,button);require(viewport!=null,"Inspector action outside scrolling form");
                    var bounds=SwingUtilities.convertRectangle(button.getParent(),button.getBounds(),viewport.getView());
                    require(bounds.x>=0&&bounds.width>0&&bounds.x+bounds.width<=viewport.getExtentSize().width,"Inspector action clipped horizontally: "+id+" "+bounds+" viewport="+viewport.getExtentSize());
                }
                inspector.setSize(size);frame.validate();context("Scene");later(200,()->{
                    require(right.equals(primary.getComponent().getBounds())&&lower.equals(secondary.getComponent().getBounds()),"Returning context changed user docking bounds");
                    var original=frame.getBounds();frame.setExtendedState(Frame.MAXIMIZED_BOTH);later(300,()->{
                        require(windowControls!=null&&windowControls.isShowing(),"No standalone caption controls");
                        var layer=frame.getLayeredPane();require(Math.abs(windowControls.getX()+windowControls.getWidth()-(layer.getWidth()-layer.getInsets().right))<=1,"Caption controls are not at the right edge");
                        capture("fii-review-layout-maximized");record("PASS review context preserves dock bounds; Inspector actions fit 220px; caption controls anchored to maximized edge");
                        frame.setExtendedState(Frame.NORMAL);frame.setBounds(original);later(300,this::verifyReady);
                    });
                });
            });
        });
    }
    private void verifyReady(){
        add("problems",bottom);add("graph.debugger",bottom);
        var outputContents=bottom.getContentManager();var closedProblems=contents.get("problems");var debugger=contents.get("graph.debugger");
        outputContents.setSelectedContent(debugger);
        require(outputContents.canCloseContents()&&closedProblems.isCloseable(),"Output tabs cannot close independently");
        require(outputContents.removeContent(closedProblems,true)&&debugger.getManager()==outputContents&&outputContents.getSelectedContent()==debugger,"Closing Problems removed Debugger/Output");
        add("problems",bottom);require(contents.get("problems")!=closedProblems&&contents.get("problems").getManager()==outputContents,"Closed Problems could not reopen");
        record("PASS review Problems closes independently, Debugger retained, Problems reopens with a fresh content lifetime");
        require(navigation.getContentManager().getContentCount()==1&&contents.get("scene.hierarchy").getManager()==groups.get("Scene Hierarchy").getContentManager(),"Scene Hierarchy must be a separate left tool window");
        require(!java.util.Arrays.asList(primary.getContentManager().getContents()).contains(contents.get("prefab.editor")),"Prefab Editor leaked into Scene context");
        add("prefab.editor",primary);
        require(contents.get("prefab.editor").getManager()==primary.getContentManager()&&primary.getAnchor()==ToolWindowAnchor.RIGHT,"Prefab not on right");
        require(FileEditorManager.getInstance(project).getOpenFiles().length==4,"Missing four Platform documents");
        NativeViewport nativeView=viewport();require(nativeView!=null&&nativeView.submittedFrames()>1,"No native viewport in IntelliJ editor");
        long main=nativeView.rootWindow();capture("ui-platform-scene");record("PASS Platform 4 documents/separate left hierarchy/right tool windows/native viewport HWND="+main+" launcher-to-project-ms="+(System.nanoTime()-started)/1e6);
        primary.setType(ToolWindowType.WINDOWED,()->primary.show(()->later(700,()->{
            Window detached=SwingUtilities.getWindowAncestor(primary.getContentManager().getComponent());long root=NativeViewport.windowHandle(detached);require(root!=0&&root!=main,"IntelliJ Window mode has no distinct HWND");
            Content active=primary.getContentManager().getSelectedContent();require(active!=null,"Floating Inspector has no selected content");
            require(active.getComponent().getClientProperty("epidemic.shortcuts") instanceof Disposable,"Floating Inspector content has no workspace actions: "+active.getDisplayName());
            require(SwingUtilities.getWindowAncestor(active.getComponent())==detached,"Floating Inspector active content is outside its window");
            try{BufferedImage image=new BufferedImage(detached.getWidth(),detached.getHeight(),BufferedImage.TYPE_INT_RGB);Graphics2D graphics=image.createGraphics();detached.printAll(graphics);graphics.dispose();ImageIO.write(image,"png",output.resolve("ui-platform-inspector-windowed.png").toFile());}catch(IOException e){throw new UncheckedIOException(e);}
            record("PASS Platform Window mode distinct HWND="+root+" native selection="+snapshot.selection());
            primary.setType(ToolWindowType.DOCKED,()->primary.show(()->{capture("ui-platform-redocked");screens(0);}));
        })));
    }
    private long unchangedRevision;
    private void screens(int index){
        List<String> ids=catalog.panels().stream().map(Catalog.Panel::id).toList();
        if(index==0)unchangedRevision=snapshot.revision();
        if(index==ids.size()){
            require(snapshot.revision()==unchangedRevision&&!snapshot.dirty(),"Shell navigation mutated authoring");
            for(Catalog.Schema schema:catalog.schemas()){
                JComponent form=InspectorForms.form(schema,features);form.setSize(520,720);layout(form);
                try{BufferedImage image=new BufferedImage(520,720,BufferedImage.TYPE_INT_RGB);Graphics2D graphics=image.createGraphics();form.printAll(graphics);graphics.dispose();Path folder=output.resolve("schemas");Files.createDirectories(folder);ImageIO.write(image,"png",folder.resolve(schema.id()+".png").toFile());}catch(IOException e){throw new UncheckedIOException(e);}
            }
            try{scripts.smoke().thenCompose(ignored->{record("PASS F-II.2 Platform C# Editor/Document, Unicode Save, fingerprint auto-save guard, dirty conflict preservation, explicit reload, reopen, bounded Editor release");try{return scripts.smokeBuild();}catch(Exception error){return CompletableFuture.<Bridge.Reply>failedFuture(error);}}).whenComplete((built,buildError)->edt(()->{
                if(buildError!=null){failure(buildError);return;}
                record("PASS F-II.2 production Build & Register, native type without Editor rebuild, SDK file:line diagnostics, failed-build last-good preservation, Directory.Build.targets not executed");
                bridge.call(7).whenComplete((undone,undoError)->edt(()->{
                    if(undoError!=null){failure(undoError);return;}
                    require(snapshot.componentTypes().stream().noneMatch(type->type.name().equals("user.SdkSmoke")),"Registry Undo retained a removed user type");
                    savePanels().whenComplete((v,e)->edt(()->{if(e!=null){failure(e);return;}record("PASS Platform U2-U7 shell smoke: actual ToolWindowManager/FileEditorProvider/ActionManager, shared native project, "+catalog.panels().size()+" panels captured; 77 form diagnostic prints; navigation left authoring clean");smokeDocuments(0);}));
                }));
            }));}catch(Exception error){failure(error);}return;
        }
        String id=ids.get(index);open(id);later(350,()->{capture("ui-platform-"+id.replace('.','-'));screens(index+1);});
    }
    private static void layout(Container parent){parent.doLayout();for(Component child:parent.getComponents())if(child instanceof Container nested)layout(nested);}
    private void smokeDocuments(int kind){
        if(kind==3){
            var doc=snapshot.documents().stream().filter(d->d.kind()==2).findFirst().orElseThrow();String id="graph.editor:"+Long.toUnsignedString(doc.id());
            bridge.call(5,Long.toUnsignedString(doc.id()),"Renamed native document").whenComplete((renamed,error)->edt(()->{
                if(error!=null){failure(error);return;}
                VirtualFile file=documents.get(id);
                require(file!=null&&file.getName().equals("Renamed native document"),"Document tab title not refreshed from native snapshot");
                for(var view:views)if(view.file()==file)require(view.title().getText().startsWith("Renamed native document"),"Document header not refreshed");
                bridge.call(6).whenComplete((saved,failure)->edt(()->{
                    if(failure!=null){failure(failure);return;}
                    require(!snapshot.dirty(),"Document Save All did not commit");
                    record("PASS F0.2 Platform native Scene/Prefab/Graph creation, typed document tabs, same-ID reuse, shared rename/header and Save All");smokeGraphAuthoring(doc);
                }));
            }));return;
        }
        bridge.call(15,Integer.toString(kind),"Native document "+kind).whenComplete((created,error)->edt(()->{
            if(error!=null){failure(error);return;}
            var doc=created.snapshot().documents().stream().filter(d->d.id()==created.snapshot().selection().document()).findFirst().orElseThrow();
            openDocument(doc);awaitDocument(doc,kind,0);
        }));
    }
    private void smokeGraphAuthoring(Bridge.Document doc) {
        String panel = "graph.editor:" + Long.toUnsignedString(doc.id());
        VirtualFile file = documents.get(panel);
        GraphEditor graph = graphViews.entrySet().stream().filter(e -> e.getKey().file() == file)
            .map(Map.Entry::getValue).findFirst().orElseThrow();
        require(Arrays.stream(FileEditorManager.getInstance(project).getAllEditors(file))
            .anyMatch(editor -> editor.getPreferredFocusedComponent() == graph.preferredFocus()),
            "Graph FileEditor doesn't delegate focus to JCEF");
        require(epidemic.launcher.NativeLauncher.available(), "No actual launcher sandbox info");
        later(1500, () -> graph.smokeCommand("create", "0", "40", "80")
            .thenCompose(created -> graph.smokeCommand("create", "1", "340", "80"))
            .thenCompose(created -> graph.smokeCommand("create", "2", "640", "80"))
            .whenComplete((created, error) -> edt(() -> {
                if (error != null) { failure(error); return; }
                var nativeGraph = snapshot.graphs().stream().filter(g -> g.document() == doc.id()).findFirst().orElseThrow();
                require(nativeGraph.nodes().size() == 3, "JSQuery didn't create native Graph nodes");
                var source = nativeGraph.nodes().getFirst();
                var target = nativeGraph.nodes().get(1);
                var output = source.ports().stream().filter(p -> p.kind() == 0 && p.direction() == 1).findFirst().orElseThrow();
                var input = target.ports().stream().filter(p -> p.kind() == 0 && p.direction() == 0).findFirst().orElseThrow();
                graph.smokeCommand("connect", Long.toUnsignedString(output.id()), Long.toUnsignedString(input.id()))
                    .thenCompose(connected -> graph.smokeCommand("move", Long.toUnsignedString(source.id()), "123.5", "-45.25"))
                    .thenCompose(moved -> graph.smokeCommand("undo"))
                    .thenCompose(undone -> graph.smokeCommand("redo"))
                    .thenCompose(redone -> graph.smokeCommand("save"))
                    .whenComplete((saved, problem) -> edt(() -> {
                        if (problem != null) { failure(problem); return; }
                        var result = snapshot.graphs().stream().filter(g -> g.document() == doc.id()).findFirst().orElseThrow();
                        require(result.edges().size() == 1 && result.nodes().getFirst().x() == 123.5 && !snapshot.dirty(),
                            "Browser command didn't commit native graph/layout/save");
                        later(1200, () -> graph.source(dom -> edt(() -> {
                            require(dom.contains("data-testid=\"node\"") && dom.contains("data-testid=\"connection\""), "Rete DOM didn't project native nodes/edge");
                            record("PASS F-II.0b packaged Rete -> JBCefJSQuery -> Java Bridge -> IPC v4 -> EditorWorkspace::Execute; 3 nodes/edge/layout/Undo/Redo/Save; native DTO rendered in React DOM");
                            var securityState = com.google.gson.JsonParser.parseString(epidemic.launcher.NativeLauncher.security()).getAsJsonObject();
                            int rendererCount = 0;
                            for (var item : securityState.getAsJsonArray("processes")) {
                                var process = item.getAsJsonObject();
                                if (!process.get("renderer").getAsBoolean()) continue;
                                ++rendererCount;
                                require(process.get("restricted").getAsBoolean() && process.get("integrity").getAsLong() <= 4096 && process.get("win32kDisabled").getAsBoolean(),
                                    "Renderer lacks a restricted low/untrusted Windows token: " + process);
                            }
                            require(rendererCount > 0, "No owned renderer process verified: " + securityState);
                            record("PASS F-II.0b native CEF sandbox: " + securityState);
                            long revision = snapshot.revision();
                            graph.smokeCommand("open").handle((reply, rejected) -> {
                                require(rejected != null, "Graph bridge exposed arbitrary operation"); return true;
                            }).thenCompose(ignored -> graph.smokeSecurity()).whenComplete((security, securityError) -> edt(() -> {
                                if (securityError != null) { failure(securityError); return; }
                                require(security.contains("\"denied\":[true,true,true]") && security.contains("\"evalDenied\":true") &&
                                    snapshot.revision() == revision, "Graph CSP/bridge denial failed: " + security);
                                record("PASS F-II.0b Graph CSP denies file/HTTPS/loopback fetch and eval; bridge rejects non-allowlisted open; revision unchanged");
                                graph.smokeConnectionCancel().thenCompose(ignored->graph.smokeDragCancel()).thenCompose(ignored -> graph.smokeCommand("save"))
                                    .whenComplete((dragSaved, dragError) -> edt(() -> {
                                        if (dragError != null) { failure(dragError); return; }
                                        record("PASS F-II.0b JCEF input: existing-edge pickup/Escape preserves connection; held node drag/Escape/release has zero native edits; next drag commits exactly one; Save");
                                        smokeFii1Graph(doc,file,graph);
                                    }));
                            }));
                        })));
                    }));
            })));
    }
    private Bridge.Graph nativeGraph(long document){return bridge.latest().snapshot().graphs().stream().filter(g->g.document()==document).findFirst().orElseThrow();}
    private CompletableFuture<Void> growGraph(GraphEditor graph,long document,int target){
        var state=nativeGraph(document);if(state.nodes().size()>=target)return CompletableFuture.completedFuture(null);
        var type=state.catalogue().stream().filter(t->t.operation()==0).findFirst().orElseThrow();
        var inputs=state.nodes().stream().filter(n->n.type()==type.type()).toList();
        if(inputs.isEmpty())return graph.smokeCommand("create",Integer.toString(state.catalogue().indexOf(type)),"40","400").thenCompose(ignored->growGraph(graph,document,target));
        int count=Math.min(64,Math.min(inputs.size(),target-state.nodes().size()));
        String ids=String.join(" ",inputs.subList(0,count).stream().map(n->Long.toUnsignedString(n.id())).toList());
        return graph.smokeCommand("copy",ids).thenCompose(ignored->graph.smokeCommand("paste","40","400")).thenCompose(ignored->growGraph(graph,document,target));
    }
    private CompletableFuture<Void> arrangeGraph(GraphEditor graph,long document,int start){
        var nodes=nativeGraph(document).nodes();if(start>=nodes.size())return CompletableFuture.completedFuture(null);
        StringBuilder moves=new StringBuilder();int end=Math.min(start+64,nodes.size());
        for(int i=start;i<end;++i)moves.append(Long.toUnsignedString(nodes.get(i).id())).append(' ').append((i%20)*260).append(' ').append((i/20)*240).append('\n');
        return graph.smokeCommand("moves",moves.toString()).thenCompose(ignored->arrangeGraph(graph,document,end));
    }
    private CompletableFuture<Void> graphProfile(GraphEditor graph,long document,int count){
        long start=System.nanoTime();
        return growGraph(graph,document,count).thenCompose(ignored->arrangeGraph(graph,document,0))
            .thenCompose(ignored->graph.smokeCanvasReport(count,0)).thenAccept(report->{
                var state=com.google.gson.JsonParser.parseString(report).getAsJsonObject();
                require(!state.get("injected").getAsBoolean()&&state.get("images").getAsInt()==0,"Graph HTML injection: "+report);
                var memory=com.google.gson.JsonParser.parseString(epidemic.launcher.NativeLauncher.security()).getAsJsonObject();
                long peak=0;int renderers=0;for(var item:memory.getAsJsonArray("processes")){
                    var process=item.getAsJsonObject();if(!process.get("renderer").getAsBoolean())continue;
                    require(process.get("memoryValid").getAsBoolean()&&process.get("peakWorkingSet").getAsLong()>0,"Renderer memory not observed");
                    ++renderers;peak+=process.get("peakWorkingSet").getAsLong();
                }
                require(renderers>0,"No renderer memory profile");
                record("PASS F-II.1 JCEF native projection nodes="+count+" roundtrip_ms="+(System.nanoTime()-start)/1_000_000+" renderer_peak_working_set_bytes="+peak+" JS="+state.get("metrics"));
            }).thenCompose(ignored->graph.smokeHeap()).thenAccept(heap->record("INFO F-II.1 CDP Runtime.getHeapUsage nodes="+count+" "+heap));
    }
    private CompletableFuture<Void> smokeGraphInspectorDraft(GraphEditor graph,long document){
        var input=nativeGraph(document).nodes().get(3);var result=new CompletableFuture<Void>();
        graph.smokeCommand("select",Long.toUnsignedString(input.id())).whenComplete((reply,error)->edt(()->{
            if(error!=null){result.completeExceptionally(error);return;}
            later(200,()->{
                var field=(JTextField)named(tools.view("graph.inspector"),"graph.preview-default");
                require(field!=null&&field.isEnabled(),"No real Graph Inspector input control");field.setText("9");
                saveProject().whenComplete((saved,saveError)->edt(()->{
                    if(saveError!=null){result.completeExceptionally(saveError);return;}
                    require(!snapshot.dirty()&&nativeGraph(document).nodes().get(3).previewDefault()==9,"Save ignored uncommitted Graph Inspector draft");
                    long revision=snapshot.revision();field.setText("not-an-integer");
                    saveProject().whenComplete((invalid,invalidError)->edt(()->{
                        require(invalidError!=null&&snapshot.revision()==revision&&nativeGraph(document).nodes().get(3).previewDefault()==9,"Invalid Graph Inspector input reached Save");
                        tools.cancelDrafts(document);
                        graph.smokeCommand("undo").whenComplete((undone,undoError)->edt(()->{
                            if(undoError!=null)result.completeExceptionally(undoError);
                            else {require(nativeGraph(document).nodes().get(3).previewDefault()==7,"Graph Inspector draft didn't use native Undo");record("PASS F-II.1 Node Inspector draft flushed before Save; invalid draft blocked Save; native Undo restored Input default");result.complete(null);}
                        }));
                    }));
                }));
            });
        }));return result;
    }
    private void smokeFii1Graph(Bridge.Document doc,VirtualFile file,GraphEditor graph){
        long document=doc.id();
        graphProfile(graph,document,100).thenCompose(ignored->{
            var before=List.copyOf(nativeGraph(document).nodes());
            return graph.smokeSelectAll().thenCompose(nothing->graph.smokeDragCancel()).thenCompose(nothing->{
                var after=nativeGraph(document).nodes();double dx=after.getFirst().x()-before.getFirst().x(),dy=after.getFirst().y()-before.getFirst().y();
                require(dx!=0&&dy!=0,"Group drag missed selected nodes");
                for(int i=0;i<64;++i)require(Math.abs(after.get(i).x()-before.get(i).x()-dx)<0.000001&&Math.abs(after.get(i).y()-before.get(i).y()-dy)<0.000001,"Group drag lost relative positions");
                return graph.smokeCommand("undo").thenAccept(reply->{require(nativeGraph(document).nodes().equals(before),"64-node UI drag wasn't one Undo");record("PASS F-II.1 64-node JCEF group drag/Escape rollback; relative positions preserved; one native Undo");});
            });
        }).thenCompose(ignored->{
            var input=nativeGraph(document).nodes().stream().filter(n->nativeGraph(document).catalogue().stream().anyMatch(t->t.operation()==0&&t.type()==n.type())).findFirst().orElseThrow();
            return graph.smokeCommand("settings",Long.toUnsignedString(input.id()),"<img src=x onerror=window.graphInjected=1>","7","</script><script>window.graphInjected=1</script>","Group <b>text</b>","3");
        }).thenCompose(ignored->graph.smokeCanvasReport(100,0)).thenCompose(report->{
            var state=com.google.gson.JsonParser.parseString(report).getAsJsonObject();require(state.get("literal").getAsBoolean()&&!state.get("injected").getAsBoolean()&&state.get("images").getAsInt()==0,"Native text was not HTML encoded: "+report);
            return smokeGraphInspectorDraft(graph,document).thenCompose(ignored->graphProfile(graph,document,500));
        }).thenCompose(ignored->{
            long revision=snapshot.revision();
            return graph.smokePayload("[".repeat(12)+"]".repeat(12)).handle((reply,error)->{
                require(error!=null&&error.toString().contains("ui.graph_depth_limit")&&snapshot.revision()==revision,"Deep JSON reached native owner");return true;
            });
        }).thenCompose(ignored->graph.smokePayload(" ".repeat(65537)).handle((reply,error)->{
            require(error!=null&&error.toString().contains("ui.graph_message_limit"),"Oversized JSON reached native owner");return true;
        })).thenCompose(ignored->graph.smokeOversizedSnapshot()).thenCompose(report->{
            var state=com.google.gson.JsonParser.parseString(report).getAsJsonObject();
            require(state.get("before").getAsInt()==500&&state.get("after").getAsInt()==500&&state.get("status").getAsString().contains("Invalid Graph snapshot limits"),"2000-node snapshot was not safely rejected");
            return graph.smokeCommand("save");
        }).whenComplete((result,error)->edt(()->{
            if(error!=null){failure(error);return;}
            record("PASS F-II.1 native HTML text encoding, JSON depth/size guards; 2000 nodes rejected under unchanged native 1024-node limit; no mutation");
            graph.smokeReviewInteractions().thenCompose(ignored->{record("PASS review Graph Input inline draft/Save, invalid Save rejection, Escape, grouped Add menu and outside click");return graph.smokeClipboardAndConnection();}).thenCompose(ignored->{record("PASS review Graph shortcut copy/paste/cut with atomic Undo; picked edge Delete/Undo via actual JCEF input");return graph.smokeAddDuringConnection();}).thenCompose(ignored->{record("PASS review Graph Add during connection resumes original socket; Escape/Undo preserves topology");return smokeGraphReferences(doc,graph);}).whenComplete((ignored,problem)->edt(()->{
                if(problem!=null){failure(problem);return;}smokeGraphLifecycle(doc,file,graph);
            }));
        }));
    }
    private void smokeGraphLifecycle(Bridge.Document doc, VirtualFile file, GraphEditor old) {
        bridge.call(6).whenComplete((saved,error)->edt(()->{if(error!=null){failure(error);return;}smokeSavedGraphLifecycle(doc,file,old);}));
    }
    private void smokeSavedGraphLifecycle(Bridge.Document doc, VirtualFile file, GraphEditor old) {
        record("INFO Graph lifecycle close saved FileEditor");
        FileEditorManager.getInstance(project).closeFile(file);
        waitFor(()->old.released()&&FileEditorManager.getInstance(project).getAllEditors(file).length==0, 0, () -> {
            record("INFO Graph lifecycle disposed browser and closed all file editors");
            // Exercise a real busy controller deterministically. The Open must
            // survive Loading while this native Save is awaiting its reply.
            var savedAgain=new CompletableFuture<Bridge.Reply>();
            saveReady(bridge,snapshot.project(),savedAgain);
            savedAgain.whenComplete((reply,error)->{if(error!=null)edt(()->failure(error));});
            openDocument(doc);
            waitFor(() -> graphViews.entrySet().stream().anyMatch(e -> e.getKey().file() == file && e.getValue() != old), 0, () -> {
                inFloatingEditor(file, window -> {
                    require(NativeViewport.windowHandle(window) != 0, "Graph has no Windows HWND");
                    record("PASS F-II.0b Graph FileEditor close/reopen queued behind native Save, disposed browser/query and created a fresh view; independent HWND=" + NativeViewport.windowHandle(window));
                    smokeWindowClose(window, Messages.NO);
                    waitFor(() -> !window.isDisplayable() && ready(), 0, this::smokeScalarClose);
                });
            });
        });
    }
    private CompletableFuture<Void> smokeGraphReferences(Bridge.Document document,GraphEditor graph) {
        var completion=new CompletableFuture<Void>();long scene=snapshot.entry();
        bridge.call(29,"create",Long.toUnsignedString(scene),"0").thenCompose(created->{
            long entity=created.snapshot().selection().element();
            int index=-1;var catalogue=nativeGraph(document.id()).catalogue();for(int i=0;i<catalogue.size();++i)if(catalogue.get(i).name().equals("Is Entity Valid"))index=i;
            return graph.smokeCommand("create",""+index,"160","80").thenApply(reply->entity);
        }).whenComplete((entity,error)->edt(()->{
            if(error!=null){completion.completeExceptionally(error);return;}
            var check=nativeGraph(document.id()).nodes().getLast();long input=check.ports().stream().filter(p->p.direction()==0).findFirst().orElseThrow().id();
            later(800,()->graph.smokeReferenceHit(input).whenComplete((hit,hitError)->edt(()->{
                if(hitError!=null){completion.completeExceptionally(hitError);return;}
                require(hit.document()==document.id()&&hit.port()==input&&Double.isFinite(hit.x()),"JCEF/AWT reference hit lost native port identity");
                long revision=snapshot.revision();
                require(graph.component().isShowing(),"Reference smoke source Graph is not showing");
                var token=referenceDrag.graphTransfer(graph.component(),hit);
                referenceDrag.dropScene(token,scene,entity,graph.component());
                waitFor(()->snapshot.revision()==revision+1,0,()->{
                    var reference=nativeGraph(document.id()).nodes().getLast();
                    require(reference.reference()!=null&&reference.reference().placement()==entity&&reference.referenceAvailable(),"Graph/Scene coordinator did not publish native reference");
                    bridge.call(29,"delete",Long.toUnsignedString(scene),Long.toUnsignedString(entity)).whenComplete((deleted,deleteError)->edt(()->{
                        if(deleteError!=null){completion.completeExceptionally(deleteError);return;}
                        later(800,()->graph.smokeReferenceReport().whenComplete((report,reportError)->edt(()->{
                            if(reportError!=null){completion.completeExceptionally(reportError);return;}
                            require(com.google.gson.JsonParser.parseString(report).getAsJsonObject().get("missing").getAsBoolean(),"Rete did not render Missing Reference");
                            bridge.call(7).thenCompose(restored->bridge.call(6)).whenComplete((saved,saveError)->edt(()->{
                                if(saveError!=null){completion.completeExceptionally(saveError);return;}
                                require(nativeGraph(document.id()).nodes().getLast().referenceAvailable()&&referenceDrag.activeSessions()==0,"Restore/lifetime cleanup failed");
                                record("PASS F-II.3 actual JCEF/AWT hit coordinates, native probe/coordinator transaction, typed DTO projection, Missing/Restore rendering; physical OLE pointer transfer/DPI remain manual NOT RUN");completion.complete(null);
                            }));
                        })));
                    }));
                });
            })));
        }));return completion;
    }
    private void awaitDocument(Bridge.Document doc,int kind,int attempts){
        String id=new Bridge.DocumentKey(bridge.latest().generation(),snapshot.project(),doc.kind(),doc.id()).panel()+":"+Long.toUnsignedString(doc.id());
        VirtualFile file=documents.get(id);
        if(file==null||FileEditorManager.getInstance(project).getEditors(file).length==0||!ready()){
            require(attempts<30,"Native document FileEditor did not become ready");later(100,()->awaitDocument(doc,kind,attempts+1));return;
        }
        require(resolveDocument(file).id()==doc.id(),"FileEditor has no current typed native identity");
        int count=views.size();var existing=Set.copyOf(views);openDocument(doc);
        later(150,()->{
            require(documents.get(id)==file&&views.size()==count&&Set.copyOf(views).equals(existing),"Duplicate native document view/owner on second Open");
            smokeDocuments(kind+1);
        });
    }
    private static JComponent named(Container root,String name){
        if(root instanceof JComponent component&&name.equals(component.getName()))return component;
        for(Component child:root.getComponents())if(child instanceof Container container){var found=named(container,name);if(found!=null)return found;}
        return null;
    }
    private void waitFor(java.util.function.BooleanSupplier condition,int attempt,Runnable next){
        if(condition.getAsBoolean()){next.run();return;}
        require(attempt<50,"Timed out waiting for asynchronous document close/open; service="+service+" native="+Arrays.toString(NativeViewport.metrics())+" sprites="+(snapshot==null?0:snapshot.assetState().sprites().size())+" ui="+uiViews.values().stream().map(ui->ui.identity().id()+":"+(ui.viewport()==null?"flow":ui.viewport().getWidth()+"x"+ui.viewport().getHeight()+" showing="+ui.viewport().isShowing()+" frames="+ui.viewport().submittedFrames()+" hwnd="+ui.viewport().rootWindow()+" metrics="+Arrays.toString(ui.viewport().gameUiMetrics()))).toList()+" guards="+floatingGuards.size()+" views="+views.size()+" windows="+floatingGuards.keySet().stream().map(w->"showing="+w.isShowing()+", displayable="+w.isDisplayable()).toList());later(100,()->waitFor(condition,attempt+1,next));
    }
    private void smokeScalarClose(){
        require(com.intellij.openapi.vfs.VirtualFilePreCloseCheck.Companion.getEP_NAME().getExtensionsIfPointIsRegistered().stream().anyMatch(check->check instanceof DocumentCloseCheck),"Native document pre-close extension not registered");
        bridge.call(15,"1","Scalar Player","registered-components").thenCompose(created->{
            long id=created.snapshot().selection().document();var node=created.snapshot().nodes().stream().filter(n->n.document()==id&&n.kind()==2).findFirst().orElseThrow();
            return bridge.call(9,"2",Long.toUnsignedString(id),Long.toUnsignedString(node.id()));
        }).thenCompose(selected->bridge.call(6)).whenComplete((saved,error)->edt(()->{
            if(error!=null){failure(error);return;}
            long id=snapshot.selection().document();var doc=snapshot.documents().stream().filter(d->d.id()==id).findFirst().orElseThrow();
            openDocument(doc);open("prefab.editor");String panel="prefab.canvas:"+Long.toUnsignedString(id);
            waitFor(()->documents.containsKey(panel)&&FileEditorManager.getInstance(project).getEditors(documents.get(panel)).length>0&&ready(),0,()->{
                var field=snapshot.fields().stream().filter(f->f.kind()==3&&f.editable()).findFirst().orElseThrow();
                JTextField input=(JTextField)named(tools.view("prefab.editor"),field.key());require(input!=null,"No real scalar control in Inspector");input.setText("F0 saved UI draft");
                saveProject().whenComplete((reply,failed)->edt(()->{
                    if(failed!=null){failure(failed);return;}
                    require(!snapshot.dirty()&&snapshot.fields().stream().anyMatch(f->f.key().equals(field.key())&&f.value().equals("F0 saved UI draft")),"Save raced or ignored uncommitted scalar input");
                    smokeTabCloseAfterEdit(documents.get(panel),id,field.key());
                }));
            });
        }));
    }
    private void smokeTabCloseAfterEdit(VirtualFile file,long id,String key){
        int prompts=smokeClosePrompts;smokeWindowChoice=Messages.CANCEL;
        JTextField input=(JTextField)named(tools.view("prefab.editor"),key);input.setText("Pending tab-close edit");input.postActionEvent();
        var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);
        var tab=manager.getCurrentWindow().getTabbedPane().getTabs().findInfo(file);
        require(tab!=null,"Native document tab missing");
        var close=Arrays.stream(((DefaultActionGroup)tab.getTabLabelActions()).getChildren(ActionManager.getInstance()))
            .filter(CheckedTabClose.class::isInstance).findFirst().orElseThrow();
        close.actionPerformed(AnActionEvent.createEvent(DataContext.EMPTY_CONTEXT,new Presentation(),"EditorTab",ActionUiKind.NONE,null));
        require(manager.isFileOpen(file),"Tab X closed before pending edit completed");
        waitFor(()->smokeClosePrompts>prompts&&ready(),0,()->{
            smokeWindowChoice=null;
            require(manager.isFileOpen(file)&&snapshot.fields().stream().anyMatch(f->f.key().equals(key)&&f.value().equals("Pending tab-close edit")),"Deferred tab Cancel lost the committed edit/view");
            record("PASS F0 real tab X deferred until scalar completion; Cancel retained native edit and view");smokeCloseChoices(file,id);
        });
    }
    private void inFloatingEditor(VirtualFile file,java.util.function.Consumer<Window> next){
        ((com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project)).openFileInNewWindow(file,false);
        waitFor(()->floatingGuards.keySet().stream().anyMatch(window->window.isShowing()&&views.stream().anyMatch(view->view.file()==file&&SwingUtilities.getWindowAncestor(view.component())==window))&&ready(),0,()->{
            Window window=floatingGuards.keySet().stream().filter(w->views.stream().anyMatch(view->view.file()==file&&SwingUtilities.getWindowAncestor(view.component())==w)).findFirst().orElseThrow();
            require(NativeViewport.windowHandle(window)!=0&&window!=WindowManager.getInstance().getFrame(project),"No independent Platform document window");next.accept(window);
        });
    }
    private void smokeWindowClose(Window window,int decision){
        smokeWindowChoice=decision;
        try{window.dispatchEvent(new WindowEvent(window,WindowEvent.WINDOW_CLOSING));}finally{smokeWindowChoice=null;}
    }
    private void smokeCloseChoices(VirtualFile file,long id){
        inFloatingEditor(file,window->bridge.call(5,Long.toUnsignedString(id),"Saved close name").whenComplete((renamed,error)->edt(()->{
            if(error!=null){failure(error);return;}
            require(documentModified(file),"FileEditor did not project native per-document dirty");
            long revision=snapshot.revision();smokeWindowClose(window,Messages.CANCEL);
            require(snapshot.revision()==revision&&window.isDisplayable()&&FileEditorManager.getInstance(project).isFileOpen(file),"Floating Cancel mutated/closed document");
            smokeWindowClose(window,Messages.YES);
            waitFor(()->!window.isDisplayable()&&!pendingDocumentCloses.contains(file)&&ready(),0,()->{
                require(!snapshot.dirty(),"Save close lost native save point");
                var doc=snapshot.documents().stream().filter(d->d.id()==id).findFirst().orElseThrow();openDocument(doc);
                waitFor(()->FileEditorManager.getInstance(project).getEditors(file).length>0&&ready(),0,()->inFloatingEditor(file,second->{
                    long other=snapshot.documents().stream().filter(d->d.id()!=id&&d.kind()==2).findFirst().orElseThrow().id();
                    bridge.call(5,Long.toUnsignedString(id),"Discard close name").thenCompose(reply->bridge.call(5,Long.toUnsignedString(other),"Keep other document edit")).whenComplete((changed,failed)->edt(()->{
                        if(failed!=null){failure(failed);return;}
                        smokeWindowClose(second,Messages.NO);
                        waitFor(()->!second.isDisplayable()&&!pendingDocumentCloses.contains(file)&&ready(),0,()->{
                            require(snapshot.dirty()&&snapshot.documents().stream().anyMatch(d->d.id()==id&&!d.dirty()&&d.name().equals("Saved close name"))&&snapshot.documents().stream().anyMatch(d->d.id()==other&&d.dirty()&&d.name().equals("Keep other document edit")),"Discard close changed another document or failed to restore save point");
                            saveProject().whenComplete((saved,failure)->edt(()->{if(failure!=null){failure(failure);return;}record("PASS F0 native scalar widget/flush-before-Save, per-document dirty, real floating HWND Cancel/Save/Discard close, other-document preservation; pre-close extension registered");smokeOrderedSaveClose(file,id);}));
                        });
                    }));
                }));
            });
        })));
    }
    private void smokeOrderedSaveClose(VirtualFile file,long id){
        var doc=snapshot.documents().stream().filter(d->d.id()==id).findFirst().orElseThrow();openDocument(doc);
        inFloatingEditor(file,window->bridge.call(5,Long.toUnsignedString(id),"Ordered Save close").whenComplete((changed,error)->edt(()->{
            if(error!=null){failure(error);return;}
            saveProject();smokeWindowClose(window,Messages.YES);
            waitFor(()->!window.isDisplayable()&&ready(),0,()->{
                require(!snapshot.dirty()&&snapshot.documents().stream().anyMatch(d->d.id()==id&&d.name().equals("Ordered Save close")),"Close raced an outstanding Save");
                record("PASS F0 immediate Save then floating close awaited actual native commit");smokeAssets();
            });
        })));
    }
    private void captureAssetColor(NativeViewport canvas,String filename,int rgb){
        Path target=output.resolve(filename);canvas.captureTo(target.toString());
        try{BufferedImage image=ImageIO.read(target.toFile());int count=0,left=image.getWidth(),right=0,top=image.getHeight(),bottom=0;
            // Exact-color interior proves publication; antialiased edge coverage defines geometry.
            // Measuring only full-coverage texels can trim X/Y differently by one pixel.
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){int pixel=image.getRGB(x,y)&0xffffff;if(pixel==rgb)++count;int r=(pixel>>16)&255,g=(pixel>>8)&255,b=pixel&255;boolean covered=rgb==0xff0000?r>g+50&&r>b+50:b>r+50&&b>g+50;if(covered){left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);}}
            require(count>0,"Native Renderer capture has no published sprite color: "+filename);
            require(Math.abs((right-left+1)-2*(bottom-top+1))<=2,"Native sprite aspect/clip mismatch: "+filename+" bounds="+(right-left+1)+"x"+(bottom-top+1));
            record("PASS F1 native GPU pixels "+filename+" matching="+count+" bounds="+(right-left+1)+"x"+(bottom-top+1));
        }catch(IOException error){throw new UncheckedIOException(error);}
    }
    private void smokeAssetPoll(java.util.function.BooleanSupplier condition,int attempt,Runnable next){
        if(attempt>300){failure(new IllegalStateException("F1 native asset publication timeout"));return;}
        bridge.call(26).whenComplete((reply,error)->edt(()->{if(error!=null){failure(error);return;}if(condition.getAsBoolean())next.run();else later(40,()->smokeAssetPoll(condition,attempt+1,next));}));
    }
    private void smokeAssets(){
        WindowManager.getInstance().getFrame(project).setExtendedState(java.awt.Frame.MAXIMIZED_BOTH);
        Path external=output.resolve("f1-import.png");
        CompletableFuture.runAsync(()->{try{BufferedImage image=new BufferedImage(8,4,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<4;y++)for(int x=0;x<8;x++)image.setRGB(x,y,0xffff0000);ImageIO.write(image,"png",external.toFile());}catch(IOException error){throw new UncheckedIOException(error);}},io)
        .thenCompose(v->bridge.call(18,Long.toUnsignedString(bridge.latest().snapshot().assetRevision()),external.toString(),"f1-import.png"))
        .whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);return;}
            smokeAssetPoll(()->snapshot.assets().stream().anyMatch(asset->asset.path().equals("Content/f1-import.png")),0,()->{
                var asset=snapshot.assets().stream().filter(a->a.path().equals("Content/f1-import.png")).findFirst().orElseThrow();
                var prefab=snapshot.documents().stream().filter(d->d.kind()==1).findFirst().orElseThrow();
                bridge.call(24,Long.toUnsignedString(snapshot.assetRevision()),Long.toUnsignedString(prefab.id()),Long.toUnsignedString(asset.id())).whenComplete((assigned,failed)->edt(()->{
                    if(failed!=null){failure(failed);return;}openDocument(prefab);
                    String panel="prefab.canvas:"+Long.toUnsignedString(prefab.id());
                    waitFor(()->NativeViewport.metrics().length==9&&NativeViewport.metrics()[7]>0&&NativeViewport.metrics()[8]==0,0,()->{
                        NativeViewport canvas=views.stream().filter(view->view.file()==documents.get(panel)).map(view->view.reader().nativeView(panel)).filter(Objects::nonNull).findFirst().orElseThrow();
                        captureAssetColor(canvas,"f1-native-sprite-before.png",0x00ff0000);
                        smokeAssetReimport(external,asset.id(),asset.cookedKey(),canvas);
                    });
                }));
            });
        }));
    }
    private void smokeAssetReimport(Path external,long id,String oldKey,NativeViewport canvas){
        Path source=Path.of(snapshot.path()).getParent().resolve("Content/f1-import.png");
        CompletableFuture.runAsync(()->{try{BufferedImage image=new BufferedImage(8,4,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<4;y++)for(int x=0;x<8;x++)image.setRGB(x,y,0xff0000ff);ImageIO.write(image,"png",source.toFile());}catch(IOException error){throw new UncheckedIOException(error);}},io)
        .thenCompose(v->bridge.call(19,Long.toUnsignedString(bridge.latest().snapshot().assetRevision()),Long.toUnsignedString(id)))
        .whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);return;}
            smokeAssetPoll(()->snapshot.assets().stream().anyMatch(a->a.id()==id&&!a.cookedKey().equals(oldKey)),0,()->{
                bridge.call(9,"6","0",Long.toUnsignedString(id)).whenComplete((selected,failed)->edt(()->{
                    if(failed!=null){failure(failed);return;}
                    waitFor(()->NativeViewport.metrics()[7]>0&&NativeViewport.metrics()[8]==0,0,()->later(300,()->{
                        captureAssetColor(canvas,"f1-native-sprite-after.png",0x000000ff);capture("f1-asset-details");
                        smokeExplorerActions(external,id);
                    }));
                }));
            });
        }));
    }
    private void smokeExplorerActions(Path external,long assetId){
        var explorer=tools.view("project.explorer");
        var reimport=(JButton)named(explorer,"asset.Reimport");
        require(reimport==null,"Obsolete Explorer toolbar action is still visible");
        require(snapshot.selection().kind()==6&&snapshot.selection().element()==assetId,"Asset selection changed");
        long revision=snapshot.assetState().revision();
        assetAction("Reimport",assetId);
        smokeAssetPoll(()->snapshot.assetState().revision()>revision&&snapshot.selection().element()==assetId,0,()->
            queueImport(bridge,bridge.latest().generation(),external.toString(),"f1-import.png").whenComplete((reply,error)->edt(()->{
                if(error!=null){failure(error);return;}
                var problem=contents.get("problems");
                var problemView=(JTable)named(tools.view("problems"),"problems.output");
                require(problem!=null&&problem.getManager().getSelectedContent()==problem&&
                    java.util.stream.IntStream.range(0,problemView.getRowCount()).anyMatch(row->String.valueOf(problemView.getValueAt(row,7)).contains("Import rejected: f1-import.png"))&&java.util.stream.IntStream.range(0,problemView.getRowCount()).noneMatch(row->String.valueOf(problemView.getValueAt(row,3)).equals("Info")),"Import conflict was not presented in Problems");
                var settings=com.intellij.ide.ui.UISettings.getInstance();
                require(!Boolean.getBoolean("epidemic.ui.standalone")||
                    settings.getMainMenuDisplayMode()==com.intellij.ide.ui.MainMenuDisplayMode.MERGED_WITH_MAIN_TOOLBAR,
                    "Standalone Main Menu merge setting was lost");
                saveProject().whenComplete((saved,saveError)->edt(()->{
                    if(saveError!=null){failure(saveError);return;}
                    record("PASS F1 Explorer action retained asset ID; duplicate destination opened Problems; merged toolbar mode retained");
                    smokeExplorerWorkflow().whenComplete((checked,checkError)->edt(()->{if(checkError!=null){failure(checkError);return;}record("PASS Explorer Documents/Content folder copy, stable source IDs, Unicode rename and native drop move");smokePickerCancel(problemView);}));
                }));
            })));
    }
    private boolean logContains(JTable table,String value){return java.util.stream.IntStream.range(0,table.getRowCount()).anyMatch(row->String.valueOf(table.getValueAt(row,7)).contains(value));}
    private CompletableFuture<Bridge.Reply> smokeExplorerWorkflow(){
        try{
            Path root=Path.of(snapshot.path()).getParent();
            long gen=bridge.latest().generation(),projectId=snapshot.project();
            var original=new UiPanels.ExplorerItem("folder",0,"Documents/Explorer Source");
            return explorerCall(15,"2","Explorer Root").thenComposeAsync(reply->{
                explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"copy",List.of(new UiPanels.ExplorerItem("document",reply.snapshot().selection().document(),"Documents/Explorer Root")),""));
                return explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"paste",List.of(),"Documents"));
            },this::edt).thenComposeAsync(reply->{try{
                require(reply.snapshot().documents().stream().anyMatch(d->d.name().equals("Explorer Root Copy")),"Paste into logical Documents root failed");
                Files.createDirectories(root.resolve("Documents/Explorer Target"));Files.createDirectories(root.resolve("Documents/Move Target"));
                require(!Files.exists(root.resolve("Documents/Explorer Source")),"Logical folder fixture is unexpectedly physical");
                return explorerCall(15,"2","Explorer Source/Sub/Copy Me");
            }catch(Exception error){return CompletableFuture.failedFuture(error);}},this::edt).thenComposeAsync(reply->{
                explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"copy",List.of(original),""));return explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"paste",List.of(),"Documents/Explorer Target"));
            },this::edt).thenComposeAsync(reply->{
                require(Files.isDirectory(root.resolve("Documents/Explorer Source"))&&reply.snapshot().documents().stream().anyMatch(d->d.name().equals("Explorer Target/Explorer Source/Sub/Copy Me")),"Explorer logical folder copy lost documents");
                return explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"rename",List.of(new UiPanels.ExplorerItem("folder",0,"Documents/Explorer Target/Explorer Source")),"Переименовано"));
            },this::edt).thenComposeAsync(reply->explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"drop",List.of(new UiPanels.ExplorerItem("folder",0,"Documents/Explorer Target/Переименовано")),"Documents/Move Target")),this::edt).thenComposeAsync(reply->{
                require(reply.snapshot().documents().stream().anyMatch(d->d.name().equals("Move Target/Переименовано/Sub/Copy Me")),"Explorer drop did not move native document paths");
                return explorerCall(37,"Explorer Inputs");
            },this::edt).thenComposeAsync(reply->explorerCall(37,"Explorer Outputs"),this::edt).thenComposeAsync(reply->{
                var source=reply.snapshot().assets().stream().filter(a->a.path().equals("Content/f1-import.png")).findFirst().orElseThrow();
                return explorerCall(21,Long.toUnsignedString(reply.snapshot().assetRevision()),Long.toUnsignedString(source.id()),"Explorer Inputs/copied.png").thenCompose(next->explorerSettle(next,800));
            },this::edt).thenComposeAsync(reply->{
                explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"copy",List.of(new UiPanels.ExplorerItem("folder",0,"Content/Explorer Inputs")),""));
                return explorerEdit(new UiPanels.ExplorerEdit(gen,projectId,"paste",List.of(),"Content/Explorer Outputs"));
            },this::edt).thenApply(reply->{
                var a=reply.snapshot().assets().stream().filter(asset->asset.path().equals("Content/Explorer Inputs/copied.png")).findFirst().orElseThrow();
                var b=reply.snapshot().assets().stream().filter(asset->asset.path().equals("Content/Explorer Outputs/Explorer Inputs/copied.png")).findFirst().orElseThrow();
                require(a.id()!=b.id(),"Folder duplicate aliased native source identity");return reply;
            });
        }catch(Exception error){return CompletableFuture.failedFuture(error);}
    }
    private boolean explorerContains(String name){var tree=(JTree)named(tools.view("project.explorer"),"project.explorer.tree");if(tree==null)return false;var root=(javax.swing.tree.DefaultMutableTreeNode)tree.getModel().getRoot();for(var nodes=root.depthFirstEnumeration();nodes.hasMoreElements();)if(nodes.nextElement().toString().equals(name))return true;return false;}
    private void smokeExternalExplorer(Runnable next){
        try{
            Path root=Path.of(snapshot.path()).getParent(),folder=root.resolve("External Windows Folder"),source=root.resolve("Scripts/External Windows.cs"),opaque=folder.resolve("notes.docx"),content=root.resolve("Content/External Empty Folder");
            Files.createDirectory(folder);Files.createDirectories(content);Files.writeString(source,"// external discovery",StandardOpenOption.CREATE_NEW);Files.writeString(opaque,"unsupported fixture",StandardOpenOption.CREATE_NEW);
            long revision=snapshot.revision();
            waitFor(()->explorerContains("External Windows Folder")&&explorerContains("External Empty Folder")&&explorerContains("External Windows.cs")&&explorerContains("notes.docx"),0,()->{
                require(snapshot.revision()==revision,"Filesystem inventory mutated authoring");scripts.open(opaque,1,false);
                require(logContains((JTable)named(tools.view("problems"),"problems.output"),"Unsupported file: notes.docx"),"Unsupported file was silently opened");
                try{Files.delete(source);Files.delete(opaque);Files.delete(folder);Files.delete(content);}catch(IOException error){failure(error);return;}
                waitFor(()->!explorerContains("notes.docx")&&!explorerContains("External Windows.cs"),0,()->{record("PASS external Explorer folders/C# and unsupported files appear/remove automatically without checkbox or authoring edits");next.run();});
            });
        }catch(IOException error){failure(error);}
    }
    private void smokePickerCancel(JTable problems){
        var console=(JTable)named(tools.view("console"),"console.output");
        require(logContains(console,"editor.asset_imported")&&!logContains(problems,"editor.asset_imported")&&
            !logContains(problems,"editor.asset_queued"),"Routine asset activity leaked into Problems");
        var batch=new PickerImport(bridge,bridge.latest().generation(),List.of(
            new LightVirtualFile("picker-first.png"),new LightVirtualFile("picker-unsent.png")),"");
        pickerImport=batch;
        submitImport(batch,0);
        cancelImports();
        smokeAssetPoll(()->snapshot.assetState().events().stream().anyMatch(e->e.kind()==5&&e.source().equals("picker-first.png")),0,()->{
            require(pickerImport==null&&(snapshot.flags()&64)==0&&snapshot.assetState().events().stream().noneMatch(e->
                e.source().equals("picker-unsent.png")),"Picker resubmitted files after native cancel");
            record("PASS F1 Problems/Console separation and picker cancellation before a later submission");
            smokeExternalExplorer(this::smokeInstanceInspector);
        });
    }
    private void smokeInstanceInspector(){
        bridge.call(15,"1","Nested Health","registered-components").thenCompose(nested->{
            long child=nested.snapshot().selection().document();
            long childRoot=nested.snapshot().nodes().stream().filter(n->n.document()==child&&n.kind()==2).findFirst().orElseThrow().id();
            return bridge.call(15,"1","Health placement fixture","registered-components").thenCompose(created->{
                long parent=created.snapshot().selection().document();
                long parentRoot=created.snapshot().nodes().stream().filter(n->n.document()==parent&&n.kind()==2).findFirst().orElseThrow().id();
                String scene=Long.toUnsignedString(created.snapshot().entry());
                return bridge.call(29,"link-prefab",Long.toUnsignedString(parent),Long.toUnsignedString(parentRoot),
                    Long.toUnsignedString(child)).thenCompose(link->{
                    require(link.snapshot().fields().stream().anyMatch(f->f.name().endsWith(".health / points")&&
                        f.source().equals("Inherited from Nested Health")&&!f.editable()),"Linked definition has no inherited Health");
                    return bridge.call(33,"place",scene,Long.toUnsignedString(parent),"0","0");
                }).thenCompose(first->bridge.call(33,"place",scene,Long.toUnsignedString(parent),"2","0")
                    .thenCompose(second->smokeSelect(first.snapshot().selection()).thenApply(selected->
                        new NestedHealthFixture(child,childRoot,parent,parentRoot,first.snapshot().selection(),second.snapshot().selection()))));
            });
        }).whenComplete((fixture,error)->edt(()->{
            if(error!=null){failure(error);return;}
            open("inspector");
            var panel=tools.view("inspector");
            var points=nestedPoints(snapshot);
            var control=(JTextField)named(panel,points.key());
            require(points.editable()&&control!=null&&control.isEnabled(),"Nested instance Health control is unavailable");
            control.setText("150");control.postActionEvent();
            waitFor(()->ready()&&nestedPoints(snapshot).value().equals("150")&&nestedPoints(snapshot).source().equals("instance override"),0,
                ()->smokeNestedDefault(fixture));
        }));
    }
    private record NestedHealthFixture(long child,long childRoot,long parent,long parentRoot,Bridge.Selection first,Bridge.Selection second) {}
    private Bridge.Field nestedPoints(Bridge.Snapshot value){
        return value.fields().stream().filter(f->f.name().contains(".health / points · Nested Health")).findFirst().orElseThrow();
    }
    private CompletableFuture<Bridge.Reply> smokeSelect(Bridge.Selection selected){
        return bridge.call(9,Integer.toString(selected.kind()),Long.toUnsignedString(selected.document()),Long.toUnsignedString(selected.element()));
    }
    private void smokeNestedDefault(NestedHealthFixture fixture){
        smokeSelect(new Bridge.Selection(2,fixture.child(),fixture.childRoot())).thenCompose(selected->{
            var value=selected.snapshot();
            var points=value.fields().stream().filter(f->f.name().endsWith(".health / points")&&f.editable()).findFirst().orElseThrow();
            return bridge.call(16,Long.toUnsignedString(value.selectionRevision()),points.key(),"180");
        }).thenCompose(changed->smokeSelect(new Bridge.Selection(2,fixture.parent(),fixture.parentRoot())))
            .thenCompose(parent->{
                var inherited=nestedPoints(parent.snapshot());
                require(inherited.value().equals("180")&&!inherited.editable(),"Parent definition did not display the updated linked default");
                return smokeSelect(fixture.second());
            }).thenCompose(peer->{
                require(nestedPoints(peer.snapshot()).value().equals("180"),"Peer placement did not inherit the linked default");
                return smokeSelect(fixture.first());
            }).whenComplete((selected,error)->edt(()->{
                if(error!=null){failure(error);return;}
                var points=nestedPoints(snapshot);
                require(points.value().equals("150"),"Linked default change overwrote the first instance");
                var panel=tools.view("inspector");
                var revert=(JButton)named(panel,"scalar.revert:"+points.key());
                var control=(JTextField)named(panel,points.key());
                require(revert!=null&&revert.isVisible()&&revert.isEnabled()&&control!=null,"Missing nested Revert Override control");
                layout(panel);
                require(control.getHeight()>=control.getPreferredSize().height&&control.getWidth()>0,"Revert compressed the scalar editor");
                revert.doClick();
                waitFor(()->ready()&&nestedPoints(snapshot).value().equals("180")&&!revert.isVisible(),0,()->
                    bridge.call(6).whenComplete((saved,failed)->edt(()->{
                        if(failed!=null){failure(failed);return;}
                        record("PASS F2 linked Health default reached parent and peer; real instance field and Revert kept the editor height");
                        smokePlayback();
                    })));
            }));
    }
    private void smokePlayback(){
        long revision=snapshot.revision(),identity=snapshot.project();
        bridge.call(13).thenCompose(reply->{
            require(reply.snapshot().playing()&&!reply.snapshot().dirty()&&reply.snapshot().revision()==revision,"Play changed authoring or failed to start");
            return bridge.call(14);
        }).whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);return;}
            if(reply.snapshot().playing()||reply.snapshot().project()!=identity||reply.snapshot().revision()!=revision||reply.snapshot().dirty()){
                failure(new IllegalStateException("Stop changed authoring identity/savepoint"));return;
            }
            record("PASS F0 native Play/Stop lifecycle; authoring identity/revision/savepoint retained");smokeRuntimeOverlay();
        }));
    }
    private CompletableFuture<Bridge.GraphNode> runtimeSmokeNode(long document,String name,String x,String y){
        var graph=bridge.latest().snapshot().graphs().stream().filter(g->g.document()==document).findFirst().orElseThrow();int recipe=java.util.stream.IntStream.range(0,graph.catalogue().size()).filter(i->graph.catalogue().get(i).name().equals(name)).findFirst().orElseThrow();
        return bridge.call(38,"create",Long.toUnsignedString(document),Integer.toString(recipe),x,y).thenApply(reply->reply.snapshot().graphs().stream().filter(g->g.document()==document).findFirst().orElseThrow().nodes().getLast());
    }
    private CompletableFuture<Bridge.Reply> runtimeSmokeLink(long document,Bridge.GraphNode source,String output,Bridge.GraphNode target,String input){
        return bridge.call(38,"connect",Long.toUnsignedString(document),Long.toUnsignedString(source.ports().stream().filter(p->p.name().equals(output)).findFirst().orElseThrow().id()),Long.toUnsignedString(target.ports().stream().filter(p->p.name().equals(input)).findFirst().orElseThrow().id()));
    }
    private void smokeRuntimeOverlay(){
        long[] ids=new long[3];var nodes=new Bridge.GraphNode[6];
        CompletableFuture<Bridge.Reply> setup=CompletableFuture.completedFuture(bridge.latest());
        for(var system:bridge.latest().snapshot().systems())if(system.enabled())setup=setup.thenCompose(reply->bridge.call(34,"enabled",Long.toUnsignedString(system.id()),"0"));
        setup.thenCompose(reply->bridge.call(15,"0","F4 native Runtime scene")).thenCompose(reply->{ids[0]=reply.snapshot().selection().document();return bridge.call(15,"1","F4 Health target","registered-components");})
        .thenCompose(reply->{ids[1]=reply.snapshot().selection().document();return bridge.call(15,"2","F4 Damage Wait Damage");})
        .thenCompose(reply->{ids[2]=reply.snapshot().selection().document();return runtimeSmokeNode(ids[2],"Event","40","140");})
        .thenCompose(node->{nodes[0]=node;return runtimeSmokeNode(ids[2],"Input","40","340");})
        .thenCompose(node->{nodes[1]=node;return runtimeSmokeNode(ids[2],"Input","250","340");})
        .thenCompose(node->{nodes[2]=node;return runtimeSmokeNode(ids[2],"Native Call","250","140");})
        .thenCompose(node->{nodes[3]=node;return runtimeSmokeNode(ids[2],"Wait","460","140");})
        .thenCompose(node->{nodes[4]=node;return runtimeSmokeNode(ids[2],"Native Call","670","140");})
        .thenCompose(node->{nodes[5]=node;return bridge.call(38,"inputvalue",Long.toUnsignedString(ids[2]),Long.toUnsignedString(nodes[1].id()),"7");})
        .thenCompose(reply->bridge.call(38,"inputvalue",Long.toUnsignedString(ids[2]),Long.toUnsignedString(nodes[2].id()),"120"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[0],"next",nodes[3],"in"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[1],"value",nodes[3],"argument"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[3],"next",nodes[4],"in"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[3],"result",nodes[4],"value"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[2],"value",nodes[4],"ticks"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[4],"next",nodes[5],"in"))
        .thenCompose(reply->runtimeSmokeLink(ids[2],nodes[4],"result",nodes[5],"argument"))
        .thenCompose(reply->{long root=reply.snapshot().nodes().stream().filter(n->n.document()==ids[1]&&n.kind()==2).findFirst().orElseThrow().id();return bridge.call(9,"2",Long.toUnsignedString(ids[1]),Long.toUnsignedString(root));})
        .thenCompose(reply->bridge.call(30,Long.toUnsignedString(reply.snapshot().selectionRevision()),"graph",Long.toUnsignedString(ids[2])))
        .thenCompose(reply->bridge.call(33,"place",Long.toUnsignedString(ids[0]),Long.toUnsignedString(ids[1]),"0","0"))
        .thenCompose(reply->{CompletableFuture<Bridge.Reply> all=CompletableFuture.completedFuture(reply);for(int i=0;i<4;i++)all=all.thenCompose(r->bridge.call(33,"place",Long.toUnsignedString(ids[0]),Long.toUnsignedString(ids[1]),"0","0"));return all;})
        .thenCompose(reply->bridge.call(41,"scene",Long.toUnsignedString(reply.runtime().session()),Long.toUnsignedString(ids[0])))
        .thenCompose(reply->bridge.call(6)).whenComplete((saved,error)->edt(()->{
            if(error!=null){failure(error);return;}
            var document=snapshot.documents().stream().filter(d->d.id()==ids[2]).findFirst().orElseThrow();openDocument(document);
            waitFor(()->graphViews.entrySet().stream().anyMatch(e->e.getKey().file()==documents.get("graph.editor:"+Long.toUnsignedString(ids[2])))&&ready(),0,()->{
                var graph=graphViews.entrySet().stream().filter(e->e.getKey().file()==documents.get("graph.editor:"+Long.toUnsignedString(ids[2]))).findFirst().orElseThrow().getValue();
                graph.smokeCanvasReport(6,0).thenCompose(ignored->bridge.call(13)).thenCompose(reply->bridge.call(41,"pause",Long.toUnsignedString(reply.runtime().session())))
                .thenCompose(paused->bridge.call(41,"step",Long.toUnsignedString(paused.runtime().session())).thenApply(step->{require(step.runtime().tick()==paused.runtime().tick()+1&&step.runtime().entities().stream().flatMap(e->e.fields().stream()).filter(f->f.name().equals("points")&&f.value().equals("93")).count()==5,"F4 Platform native Health/Step mismatch");return step;}))
                .whenComplete((reply,failed)->edt(()->{
                    if(failed!=null){failure(failed);return;}graph.refresh();
                    later(200,()->graph.smokeRuntimeReport().whenComplete((report,reportError)->edt(()->{
                        if(reportError!=null){failure(reportError);return;}
                        require(report.get("session").getAsString().equals(Long.toUnsignedString(reply.runtime().session()))&&report.get("tick").getAsString().equals(Long.toUnsignedString(reply.runtime().tick()))&&report.get("readonly").getAsBoolean()&&report.get("active").getAsInt()>0,"JCEF runtime highlight/session/tick/readonly mismatch: "+report);
                        bridge.call(14).whenComplete((stopped,stopError)->edt(()->{if(stopError!=null){failure(stopError);return;}record("PASS F-II.4 five Input-based scene instances all Health93 on the same native Tick/Wait/Step and JCEF active node highlight; matching session/tick; read-only Graph; safe Stop");smokeArena();}));
                    })));
                }));
            });
        }));
    }
    private void smokeArena(){
        installArena().thenCompose(reply->bridge.call(6)).thenCompose(reply->bridge.call(13)).whenComplete((started,error)->edt(()->{
            if(error!=null){failure(error);return;}
            later(500,()->bridge.call(42).whenComplete((running,failed)->edt(()->{
                if(failed!=null){failure(failed);return;}
                try{
                    var state=running.runtime();if(state.phase()!=2||state.tick()<1||state.entities().stream().noneMatch(e->!e.sprite().isEmpty())||state.trace().stream().noneMatch(e->e.state().equals("ProjectileHit")))throw new IllegalStateException("Arena UI sample did not run native projectile/PNG pipeline: "+state.state());
                    // The button can run while focus-loss input-reset/blur reports Loading.
                    // Keep the real native session and exercise the production UI command gate.
                    service=Bridge.Service.Loading;var live=bridge.latest();
                    runtimeCommand(live.runtime().connection(),live.generation(),live.runtime().session(),"stop",new String[0]).whenComplete((stopped,stopError)->edt(()->{if(stopError!=null){failure(stopError);return;}require(!stopped.runtime().live(),"Runtime Stop during transient Loading did not stop native session");record("PASS F-II.5 Arena and UI Runtime Stop accepted during transient Loading");service=Bridge.Service.Loading;playback(true);waitFor(()->snapshot.playing(),0,()->{service=Bridge.Service.Loading;playback(false);waitFor(()->!snapshot.playing()&&ready(),0,()->{record("PASS main toolbar Play/Stop during focus-loss Loading uses native runtime queue");smokeGameUi();});});}));
                }catch(Exception failure){failure(failure);}
            })));
        }));
    }
    private void smokeGameUi(){
        Bridge participant=bridge;long projectId=snapshot.project(),generation=participant.latest().generation();Path base=Path.of(snapshot.path()).getParent();
        CompletableFuture.supplyAsync(()->{try{return ScriptWorkspace.installUiFontFiles(base);}catch(IOException error){throw new CompletionException(error);}},io)
            .thenCompose(font->awaitUiIdle(participant,projectId,generation,200).thenCompose(idle->participant.call(37,"UI/Fonts")).thenCompose(r->participant.call(18,Long.toUnsignedString(participant.latest().snapshot().assetRevision()),font.toString(),"UI/Fonts/NotoSans.ttf")))
            .thenCompose(reply->awaitUiFont(bridge,snapshot.project(),bridge.latest().generation(),200))
            .thenCompose(reply->{return bridge.call(44,"starter",Long.toUnsignedString(reply.ui().sampleFont()));})
            .thenCompose(reply->bridge.call(6)).whenComplete((reply,error)->edt(()->{
                if(error!=null){failure(error);return;}
                var doc=reply.snapshot().documents().stream().filter(d->d.name().equals("UI/MainMenu")).findFirst().orElseThrow();smokeNewUiOwner(doc,()->smokeUiLifecycle(doc));
            }));
    }
    private void smokeUiLifecycle(Bridge.Document doc){
                openDocument(doc);
                String panel="ui.canvas:"+Long.toUnsignedString(doc.id());
                waitFor(()->uiViews.values().stream().anyMatch(ui->ui.identity().id()==doc.id()&&ui.viewport()!=null&&ui.viewport().submittedFrames()>5&&ui.viewport().gameUiMetrics()[0]>0&&ui.viewport().gameUiMetrics()[1]==0)&&ready(),0,()->{
                    var first=uiViews.values().stream().filter(ui->ui.identity().id()==doc.id()).findFirst().orElseThrow();
                    require(first.viewport().result().startsWith("PASS"),"UI native renderer failed: "+first.viewport().result());
                    smokeUiDraftDelete(first,()->inFloatingEditor(documents.get(panel),window->smokeFloatingUiContext(doc,window,()->{
                        waitFor(()->uiViews.values().stream().filter(ui->ui.identity().id()==doc.id()&&ui.viewport()!=null&&ui.viewport().submittedFrames()>5&&ui.viewport().gameUiMetrics()[0]>0&&ui.viewport().gameUiMetrics()[1]==0).count()>=2&&ready(),0,()->{
                            var peers=uiViews.values().stream().filter(ui->ui.identity().id()==doc.id()).toList();require(peers.size()>=2&&peers.stream().map(ui->ui.viewport().rootWindow()).distinct().count()>=2,"UI designer did not create independent HWNDs");
                            first.viewport().captureTo(output.resolve("fiii-ui-native.png").toString());
                            var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);var file=documents.get(panel);
                            for(var editor:manager.getWindows())if(editor.getComposite(file)!=null)manager.closeFile(file,editor);
                            waitFor(()->uiViews.values().stream().noneMatch(ui->ui.identity().id()==doc.id())&&peers.stream().allMatch(ui->ui.viewport().rootWindow()==0)&&ready(),0,()->{
                                openDocument(doc);waitFor(()->uiViews.values().stream().anyMatch(ui->ui.identity().id()==doc.id()&&ui.viewport().submittedFrames()>3)&&ready(),0,()->{
                                    record("PASS F-III.1 real UI FileEditor/DirectWrite imported font, independent HWND, close/reopen and renderer release");smokeUiCycles(doc,0);
                                });
                            });
                        });
                    })));
                });
    }
    private void smokeFloatingUiContext(Bridge.Document doc,Window window,Runnable next){
        var manager=(com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl)FileEditorManager.getInstance(project);
        var mainWindow=manager.getMainSplitters().getCurrentWindow();
        var options=new com.intellij.openapi.fileEditor.impl.FileEditorOpenOptions().withSelectAsCurrent(true).withRequestFocus(false);
        manager.openFile(documents.get("game.view"),mainWindow,options);
        var mainGame=views.stream().filter(view->"game.view".equals(view.file().getUserData(PanelEditorProvider.PANEL))&&view.component().isShowing()&&SwingUtilities.getWindowAncestor(view.component())==WindowManager.getInstance().getFrame(project)).findFirst().orElseThrow();
        activateDocumentView(mainGame);
        require(context.equals("Game"),"Main Game context not active before floating regression");
        floatingGuards.get(window).guard().windowActivated(new WindowEvent(window,WindowEvent.WINDOW_ACTIVATED));
        waitFor(()->context.equals("UI")&&activeDocumentView!=null&&SwingUtilities.getWindowAncestor(activeDocumentView.component())==window,0,()->{
            var ui=uiViews.get(activeDocumentView);
            require(ui!=null&&ui.identity().id()==doc.id()&&uiTool("ui.palette")==ui.palette()&&uiTool("ui.inspector")==ui.inspector(),"Floating focus retained main window context/Inspector");
            record("PASS registered floating WindowListener restores UI Palette/Inspector after main Game context");
            // The following two-surface lifetime test needs both UI tabs visible.
            manager.openFile(documents.get("ui.canvas:"+Long.toUnsignedString(doc.id())),mainWindow,options);
            views.stream().filter(view->view.file()==documents.get("ui.canvas:"+Long.toUnsignedString(doc.id()))&&SwingUtilities.getWindowAncestor(view.component())==WindowManager.getInstance().getFrame(project)).findFirst().ifPresent(this::activateDocumentView);
            next.run();
        });
    }
    private void smokeNewUiOwner(Bridge.Document menu,Runnable next){
        var ideProject=ToolWindowManager.getInstance(project).getToolWindow("Project");
        require(ideProject==null||!ideProject.isAvailable(),"Standalone exposed SDK container Project instead of game Navigation");
        bridge.call(15,"3","UI/Manually Created").whenComplete((created,error)->edt(()->{
            if(error!=null){failure(error);return;}var document=created.snapshot().documents().stream().filter(d->d.id()==created.snapshot().selection().document()).findFirst().orElseThrow();openDocument(document);
            waitFor(()->ready()&&uiViews.values().stream().anyMatch(ui->ui.identity().id()==document.id()&&named(ui.palette(),"ui.palette.add")!=null)&&bridge.latest().ui().document()==document.id(),0,()->{
                var ui=uiViews.values().stream().filter(view->view.identity().id()==document.id()).findFirst().orElseThrow();
                bridge.call(9,"0",Long.toUnsignedString(menu.id()),"0").whenComplete((stale,selectError)->edt(()->{
                    if(selectError!=null){failure(selectError);return;}require(ui.palette().getParent()!=null,"New UI palette not mounted");require(uiTool("ui.palette")==ui.palette(),"Palette followed stale global selection instead of active FileEditor");smokeUiPalette(ui,()->{((JButton)named(ui.palette(),"ui.palette.add")).doClick();
                    waitFor(()->ready()&&bridge.latest().ui().document()==document.id()&&smokeUiModel(bridge.latest().ui().model()).widgets().size()==2,0,()->{
                        require(uiTool("ui.inspector")==ui.inspector(),"Inspector owner mismatch");open("ui.hierarchy");require(uiTool("ui.hierarchy")==ui.hierarchy(),"Hierarchy owner mismatch");
                        smokeUiInspector(ui,()->saveProject().whenComplete((saved,saveError)->edt(()->{if(saveError!=null){failure(saveError);return;}groups.get("UI Hierarchy").hide(null);FileEditorManager.getInstance(project).closeFile(documents.get("ui.canvas:"+Long.toUnsignedString(document.id())));record("PASS manually created UI Palette/Inspector/Hierarchy target active document despite stale native selection; Add and Save");smokeFlowPalette(next);})));
                    });});
                }));
            });
        }));
    }
    private void smokeFlowPalette(Runnable next){
        var flow=snapshot.documents().stream().filter(d->d.kind()==4).findFirst().orElseThrow();openDocument(flow);
        waitFor(()->ready()&&uiTool("ui.palette")!=null&&named(uiTool("ui.palette"),"ui.flow.add-screen")!=null,0,()->{
            require(named(uiTool("ui.palette"),"ui.flow.add-transition")!=null&&named(uiTool("ui.palette"),"ui.palette.tree")==null,"Flow palette still offers document widgets");
            var designer=uiViews.values().stream().filter(ui->ui.identity().id()==flow.id()).findFirst().orElseThrow();var canvas=named(designer.component(),"ui.flow.canvas");
            try{var model=epidemic.editor.GameUiModel.flow(bridge.latest().ui().model());var screen=model.screens().getLast();long revision=snapshot.revision();
                for(int event:new int[]{MouseEvent.MOUSE_PRESSED,MouseEvent.MOUSE_RELEASED})canvas.dispatchEvent(new MouseEvent(canvas,event,System.currentTimeMillis(),0,(int)screen.x()+20,(int)screen.y()+20,1,false,MouseEvent.BUTTON1));
                later(350,()->{require(snapshot.revision()==revision,"Selecting Flow screen changed native revision");FileEditorManager.getInstance(project).closeFile(documents.get("ui.flow:"+Long.toUnsignedString(flow.id())));record("PASS UI Flow palette and selection without authoring mutation");smokeMissingUiReference(next);});
            }catch(IOException error){throw new UncheckedIOException(error);}
        });
    }
    private void smokeMissingUiReference(Runnable next){
        bridge.call(15,"3","UI/Deleted Reference Target").thenCompose(created->{
            long target=created.snapshot().selection().document();
            return bridge.call(15,"4","UI/Missing Reference Flow").thenCompose(flow->{
                String id=Long.toUnsignedString(flow.snapshot().selection().document());
                return bridge.call(44,"screen",id,Long.toUnsignedString(target),"Missing target","0")
                    .thenCompose(added->bridge.call(35,"delete",Long.toUnsignedString(target)))
                    .thenCompose(deleted->bridge.call(44,"inspect",id,"mock"));
            });
        }).whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);return;}
            var flow=reply.snapshot().documents().stream().filter(d->d.id()==reply.ui().document()).findFirst().orElseThrow();openDocument(flow);
            waitFor(()->ready()&&bridge.latest().ui().document()==flow.id()&&uiViews.values().stream().anyMatch(ui->ui.identity().id()==flow.id()),0,()->{
                var designer=uiViews.values().stream().filter(ui->ui.identity().id()==flow.id()).findFirst().orElseThrow();
                var label=(JLabel)named(designer.component(),"ui.document.status");
                require(label!=null&&label.getText().contains("ui.screen_document_missing")&&label.getText().startsWith("Error "),"Missing UI reference error hidden by unrelated warning");
                require(label.getToolTipText().contains("ui.flow_dead_end"),"Additional UI diagnostics lost");
                try{
                    var screen=epidemic.editor.GameUiModel.flow(bridge.latest().ui().model()).screens().getFirst();
                    var replacement=snapshot.documents().stream().filter(d->d.kind()==3).findFirst().orElseThrow();
                    bridge.call(44,"screen-set",Long.toUnsignedString(flow.id()),Long.toUnsignedString(screen.id()),"document",Long.toUnsignedString(replacement.id())).whenComplete((fixed,fixError)->edt(()->{
                        if(fixError!=null){failure(fixError);return;}
                        waitFor(()->ready()&&bridge.latest().ui().document()==flow.id()&&bridge.latest().ui().problems().stream().noneMatch(p->p.contains("ui.screen_document_missing")),0,()->{
                            require(!label.getText().contains("ui.screen_document_missing")&&(label.getToolTipText()==null||!label.getToolTipText().contains("ui.screen_document_missing")),"Repaired reference retained stale diagnostic");
                            FileEditorManager.getInstance(project).closeFile(documents.get("ui.flow:"+Long.toUnsignedString(flow.id())));record("PASS deleted UI Document reference visible ahead of warning; reassign clears diagnostic");smokeGameFit(next);
                        });
                    }));
                }catch(IOException parseError){throw new UncheckedIOException(parseError);}
            });
        }));
    }
    private void smokeGameFit(Runnable next){
        var game=new epidemic.editor.RuntimeGameView((c,g,s,a,args)->CompletableFuture.failedFuture(new IOException("qualification has no runtime")));
        var window=new JFrame("Owned Fit viewport regression");window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);window.add(game);window.setSize(1100,750);window.setVisible(true);
        later(300,()->{try{var canvas=game.viewport();var scroll=(JViewport)SwingUtilities.getAncestorOfClass(JViewport.class,canvas);require(scroll!=null&&canvas.getWidth()>400&&canvas.getHeight()>200&&canvas.getWidth()==scroll.getExtentSize().width&&canvas.getHeight()==scroll.getExtentSize().height,"Fit viewport did not fill its visible scroll extent");record("PASS Game Fit viewport native surface fills viewport");}finally{window.dispose();}next.run();});
    }
    private void smokeUiInspector(epidemic.editor.GameUiDesigner ui,Runnable next){
        var fonts=(JComboBox<?>)named(ui.inspector(),"ui.choice.Font (TTF / OTF)");require(fonts!=null&&fonts.getItemCount()>1,"Button font picker missing");
        var font=(Bridge.Asset)fonts.getItemAt(1);fonts.setSelectedIndex(1);
        waitFor(()->ready()&&smokeUiModel(bridge.latest().ui().model()).widgets().getLast().get("font").equals(Long.toUnsignedString(font.id())),0,()->{
            var current=(JComboBox<?>)named(ui.inspector(),"ui.choice.Font (TTF / OTF)");require(current.getSelectedItem() instanceof Bridge.Asset asset&&asset.id()==font.id(),"Font picker reset to Choose");
            var images=(JComboBox<?>)named(ui.inspector(),"ui.choice.Image");require(images!=null&&images.getItemCount()>1,"Button image picker missing");var image=bridge.latest().snapshot().assets().stream().filter(a->a.path().equals("Content/f1-import.png")&&!a.trashed()).findFirst().orElseThrow();images.setSelectedItem(image);
            waitFor(()->ready()&&smokeUiModel(bridge.latest().ui().model()).widgets().getLast().get("image").equals(Long.toUnsignedString(image.id())),0,()->{
                var chosen=(JComboBox<?>)named(ui.inspector(),"ui.choice.Image");require(chosen.getSelectedItem() instanceof Bridge.Asset asset&&asset.id()==image.id(),"Image picker reset to Choose");
                var tree=(JTree)named(ui.hierarchy(),"ui.hierarchy");var root=(javax.swing.tree.DefaultMutableTreeNode)tree.getModel().getRoot();var canvas=(javax.swing.tree.DefaultMutableTreeNode)root.getFirstChild();var button=(javax.swing.tree.DefaultMutableTreeNode)canvas.getLastChild();
                tree.setSelectionPath(new javax.swing.tree.TreePath(canvas.getPath()));require(named(ui.inspector(),"ui.choice.Font (TTF / OTF)")==null&&named(ui.inspector(),"ui.field.text")==null&&named(ui.inspector(),"ui.choice.OnClick / OnChange")==null,"Canvas exposes Button fields");
                tree.setSelectionPath(new javax.swing.tree.TreePath(button.getPath()));var fold=(JToggleButton)named(ui.inspector(),"section.Layout / anchors");fold.doClick();tree.setSelectionPath(new javax.swing.tree.TreePath(canvas.getPath()));tree.setSelectionPath(new javax.swing.tree.TreePath(button.getPath()));require(!((JToggleButton)named(ui.inspector(),"section.Layout / anchors")).isSelected(),"Collapsed section state lost");((JToggleButton)named(ui.inspector(),"section.Layout / anchors")).doClick();
                final int expected;try{int source=ImageIO.read(Path.of(snapshot.path()).getParent().resolve(image.path()).toFile()).getRGB(0,0);int tint=(int)Long.parseUnsignedLong(smokeUiModel(bridge.latest().ui().model()).widgets().getLast().get("foreground"));expected=(((source>>16)&255)*((tint>>16)&255)/255<<16)|(((source>>8)&255)*((tint>>8)&255)/255<<8)|((source&255)*(tint&255)/255);}catch(IOException error){throw new UncheckedIOException(error);}
                waitFor(()->{try{ui.viewport().draw();Path capture=output.resolve("fiii-button-image.png");ui.viewport().captureTo(capture.toString());var pixels=ImageIO.read(capture.toFile());for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++)if((pixels.getRGB(x,y)&0xffffff)==expected)return true;return false;}catch(IOException error){throw new UncheckedIOException(error);}},0,()->{record("PASS typed UI Inspector: assignments/collapse and actual native Button texture GPU pixels");smokeUiStyleAssets(ui,font,image,next);});
            });
        });
    }
    private void smokeUiStyleAssets(epidemic.editor.GameUiDesigner ui,Bridge.Asset font,Bridge.Asset image,Runnable next){
        String doc=Long.toUnsignedString(ui.identity().id()),widget=Long.toUnsignedString(smokeUiModel(bridge.latest().ui().model()).widgets().getLast().id());
        bridge.call(44,"style-add",doc,"Inherited QA assets").thenCompose(created->{String style=Long.toUnsignedString(smokeUiModel(created.ui().model()).styles().getLast().id());return bridge.call(44,"style-set",doc,style,"font",Long.toUnsignedString(font.id())).thenCompose(r->bridge.call(44,"style-set",doc,style,"image",Long.toUnsignedString(image.id()))).thenCompose(r->bridge.call(44,"properties",doc,widget,"style "+style+" styleOverride 0 font 0 image 0"));}).whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);return;}
            waitFor(()->ready()&&smokeUiModel(bridge.latest().ui().model()).widgets().getLast().get("font").equals("0")&&((JComboBox<?>)named(ui.inspector(),"ui.choice.Font (TTF / OTF)")).getSelectedItem() instanceof Bridge.Asset selected&&selected.id()==font.id(),0,()->{var chosen=((JComboBox<?>)named(ui.inspector(),"ui.choice.Image")).getSelectedItem();require(chosen instanceof Bridge.Asset selected&&selected.id()==image.id(),"Inherited native image reset to Choose");record("PASS shared Style effective native Font/Image pickers with explicit local assets cleared");smokeUiActionPickers(ui,0,next);});
        }));
    }
    private void smokeUiActionPickers(epidemic.editor.GameUiDesigner ui,int index,Runnable next){
        String doc=Long.toUnsignedString(ui.identity().id()),widget=Long.toUnsignedString(smokeUiModel(bridge.latest().ui().model()).widgets().getLast().id());
        if(index==4){bridge.call(44,"properties",doc,widget,"action 0").whenComplete((r,e)->edt(()->{if(e!=null)failure(e);else next.run();}));return;}
        var dto=bridge.latest().ui();String label,properties;Object selected;
        switch(index){
            case 0->{var event=dto.events().getFirst();label="Graph / C# route";selected=event;properties="action 8 targetPlacement "+Long.toUnsignedString(event.placement())+" event \"event:"+Long.toUnsignedString(event.id())+"\"";}
            case 1->{var operation=dto.operations().getFirst();label="Native operation";selected=operation;properties="action 9 event \""+operation.id()+"\"";}
            case 2->{var signal=dto.signals().getFirst();label="UI Signal";selected=signal;properties="action 11 event \""+signal.name()+"\"";}
            case 3->{var prefab=snapshot.documents().stream().filter(d->d.kind()==1).findFirst().orElseThrow();label="Purchase Prefab";selected=prefab;properties="action 10 targetPrefab "+Long.toUnsignedString(prefab.id());}
            default->throw new IllegalArgumentException("UI action picker index");
        }
        bridge.call(44,"properties",doc,widget,properties).whenComplete((reply,error)->edt(()->{
            if(error!=null){failure(error);return;}
            waitFor(()->ready()&&named(ui.inspector(),"ui.choice."+label) instanceof JComboBox<?> picker&&Objects.equals(picker.getSelectedItem(),selected),0,()->{record("PASS native UI action selection retained: "+label);smokeUiActionPickers(ui,index+1,next);});
        }));
    }
    private void smokeUiPalette(epidemic.editor.GameUiDesigner ui,Runnable next){
        open("ui.palette");var tree=(JTree)named(ui.palette(),"ui.palette.tree");require(tree!=null,"UI Document palette tree missing");
        long revision=snapshot.revision();var root=(javax.swing.tree.DefaultMutableTreeNode)tree.getModel().getRoot();
        for(int index=0;index<root.getChildCount();index++){var category=(javax.swing.tree.DefaultMutableTreeNode)root.getChildAt(index);var path=new javax.swing.tree.TreePath(category.getPath());tree.setSelectionPath(path);var bounds=tree.getPathBounds(path);require(bounds!=null,"Palette category not visible");tree.dispatchEvent(new MouseEvent(tree,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,bounds.x+8,bounds.y+bounds.height/2,2,false,MouseEvent.BUTTON1));}
        require(!((JButton)named(ui.palette(),"ui.palette.add")).isEnabled(),"Category enabled Add Widget");
        later(250,()->{require(snapshot.revision()==revision,"Palette category double-click created a widget");for(var nodes=root.depthFirstEnumeration();nodes.hasMoreElements();){var node=(javax.swing.tree.DefaultMutableTreeNode)nodes.nextElement();if(node.getUserObject() instanceof Integer kind&&kind==4){tree.setSelectionPath(new javax.swing.tree.TreePath(node.getPath()));break;}}next.run();});
    }
    private static epidemic.editor.GameUiModel.Document smokeUiModel(String encoded){try{return epidemic.editor.GameUiModel.document(encoded);}catch(IOException error){throw new UncheckedIOException(error);}}
    private void smokeUiDraftDelete(epidemic.editor.GameUiDesigner ui,Runnable next){
        var model=smokeUiModel(bridge.latest().ui().model());
        var selected=model.widgets().getLast();
        var field=(JTextField)named(ui.inspector(),"ui.field.width");
        require(field!=null,"UI width editor missing");open("ui.inspector");field.requestFocusInWindow();
        waitFor(field::hasFocus,0,()->smokeUiEscapeDraft(ui,field,selected.get("width"),()->smokeUiDeleteDraft(ui,model,selected,field,next)));
    }
    private void smokeUiEscapeDraft(epidemic.editor.GameUiDesigner ui,JTextField field,String saved,Runnable next){
        require(field.hasFocus(),"Width field must retain focus for Escape regression");field.setText("invalid");
        ui.commitDrafts().whenComplete((ignored,error)->edt(()->{require(error!=null&&ui.hasDrafts(),"Invalid width did not reject Save");later(100,()->{field.getActionMap().get("ui.revert").actionPerformed(new java.awt.event.ActionEvent(field,0,"Escape"));require(field.hasFocus()&&field.getText().equals(saved)&&!ui.hasDrafts(),"Escape failed to restore focused invalid UI field");require(field.getBorder().equals(UIManager.getBorder("TextField.border")),"Escape retained error border");record("PASS UI invalid Save / focused Escape restores native value, clean draft and field border");next.run();});}));
    }
    private void smokeUiDeleteDraft(epidemic.editor.GameUiDesigner ui,epidemic.editor.GameUiModel.Document model,epidemic.editor.GameUiModel.Widget selected,JTextField field,Runnable next){
        field.setText("invalid");require(ui.hasDrafts(),"UI draft was not recorded");
        open("ui.hierarchy");var tree=(JTree)named(ui.hierarchy(),"ui.hierarchy");require(tree!=null,"UI hierarchy missing");tree.requestFocusInWindow();
        later(100,()->{
            tree.getActionMap().get("delete").actionPerformed(new java.awt.event.ActionEvent(tree,0,"delete"));
            waitFor(()->ready()&&!ui.hasDrafts()&&bridge.latest().ui().document()==ui.identity().id()&&smokeUiModel(bridge.latest().ui().model()).widgets().size()==model.widgets().size()-1,0,()->{
                bridge.call(7).whenComplete((restored,error)->edt(()->{
                    if(error!=null){failure(error);return;}
                    var widget=smokeUiModel(restored.ui().model()).widgets().stream().filter(w->w.id()==selected.id()).findFirst().orElseThrow();
                    require(widget.get("width").equals(selected.get("width")),"UI draft was published during Delete/Undo");
                    saveProject().whenComplete((saved,saveError)->edt(()->{if(saveError!=null){failure(saveError);return;}require(!ui.hasDrafts()&&!saved.snapshot().dirty(),"Deleted UI draft blocked Save");record("PASS F-III.1 invalid width draft + hierarchy Delete/Undo/Save clears orphan and preserves native value");next.run();}));
                }));
            });
        });
    }
    private void smokeUiCycles(Bridge.Document doc,int count){
        if(count==98){record("PASS F-III.1 100 UI preview lifetimes, native surfaces released after every close");recoverSmoke();return;}
        String panel="ui.canvas:"+Long.toUnsignedString(doc.id());
        var old=uiViews.values().stream().filter(ui->ui.identity().id()==doc.id()).findFirst().orElseThrow();
        FileEditorManager.getInstance(project).closeFile(documents.get(panel));
        waitFor(()->uiViews.values().stream().noneMatch(ui->ui.identity().id()==doc.id())&&old.viewport().rootWindow()==0&&ready(),0,()->{
            openDocument(doc);waitFor(()->uiViews.values().stream().anyMatch(ui->ui.identity().id()==doc.id()&&ui.viewport().submittedFrames()>2&&ui.viewport().gameUiMetrics()[0]>0)&&ready(),0,()->smokeUiCycles(doc,count+1));
        });
    }
    private void smokeCloseAllViews(){
        var doc=snapshot.documents().stream().filter(d->d.kind()==0).findFirst().orElseThrow();openDocument(doc);
        String panel="scene.editor:"+Long.toUnsignedString(doc.id());
        waitFor(()->documents.containsKey(panel)&&FileEditorManager.getInstance(project).getEditors(documents.get(panel)).length>0&&ready(),0,()->inFloatingEditor(documents.get(panel),window->{
            require(FileEditorManager.getInstance(project).getAllEditors(documents.get(panel)).length>=2,"No peer Scene views for project-close regression");
            record("INFO F0 project close with peer Scene editors/native surfaces across independent windows");close(true);
        }));
    }
    private void recoverSmoke(){
        recoveryProject=snapshot.project();recoveryViews=views.size();recoveryReaders=Set.copyOf(views);recoveryBounds=WindowManager.getInstance().getFrame(project).getBounds();expectedDisconnect=true;recoveringSmoke=true;
        Path executable=Path.of(System.getProperty("epidemic.ui.backend")).toAbsolutePath();
        ProcessHandle child=ProcessHandle.current().children().filter(p->p.info().command().map(c->Path.of(c).equals(executable)).orElse(false)).findFirst().orElseThrow();
        child.destroyForcibly();child.onExit().whenComplete((v,e)->edt(()->later(250,()->{
            require(service==Bridge.Service.Error&&snapshot.project()==recoveryProject&&opened,"Disconnect discarded layout/read snapshot");
            expectedDisconnect=false;reconnect();
        })));
    }
    @Override public void dispose(){disposed=true;referenceDrag.close();scripts.close();ProjectManager.getInstance().removeProjectManagerListener(closeGuard);if(bridge!=null)bridge.close();if(launcher!=null)launcher.dispose();if(menu!=null){ActionManager actions=ActionManager.getInstance();((DefaultActionGroup)actions.getAction("MainMenu")).remove(menu);actions.unregisterAction("Epidemic.MainMenu");}io.shutdownNow();for(var entry:List.copyOf(floatingGuards.entrySet())){entry.getKey().removeWindowListener(entry.getValue().guard());entry.getValue().originals().forEach(entry.getKey()::addWindowListener);}floatingGuards.clear();for(var graph:graphViews.values())com.intellij.openapi.util.Disposer.dispose(graph);graphViews.clear();views.clear();}
}
