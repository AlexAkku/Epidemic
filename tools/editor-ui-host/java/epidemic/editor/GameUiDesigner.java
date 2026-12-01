package epidemic.editor;

import epidemic.u1.NativeViewport;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.dnd.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.tree.*;

/** FileEditor content. All persisted edits and geometry come from the native owner. */
public final class GameUiDesigner implements AutoCloseable {
    public interface Commands {CompletableFuture<Bridge.Reply> execute(long generation,long revision,int opcode,String...args);}
    private final Bridge.DocumentKey identity;
    private final Supplier<Bridge.Reply> latest;
    private final Commands commands;
    private final JPanel root=new JPanel(new BorderLayout()),palette=new JPanel(new BorderLayout()),inspector=new JPanel(new BorderLayout());
    private final NativeViewport canvas;
    private final JLabel status=new JLabel("Loading native UI document…");
    private final JTree hierarchy=new JTree(new DefaultMutableTreeNode("UI"));
    private final LinkedHashSet<Long> selected=new LinkedHashSet<>();
    private final Map<String,JTextField> editors=new LinkedHashMap<>();
    private final Map<String,String> drafts=new LinkedHashMap<>();
    private GameUiModel.Document document;
    private GameUiModel.Flow flow;
    private Bridge.GameUi dto=Bridge.GameUi.empty();
    private final FlowCanvas flowCanvas=new FlowCanvas();
    private final JScrollPane outline=new JScrollPane(hierarchy);
    private final JPanel propertyForm=new JPanel();
    private JPanel sectionBody=propertyForm;
    private final Set<String> collapsedSections=new HashSet<>();
    private long selectedScreen;
    private boolean closed,updating,inspecting,mock=true,livePreview;
    private CompletableFuture<Bridge.Reply> mutationTail=CompletableFuture.completedFuture(null);
    private long formWidget,requestedRevision=-1;
    private String appliedModel="";
    private boolean treeReady;
    private double zoom=1,panX,panY;
    private int paletteKind=4;
    private double[] start,delta={0,0,0,0,0};
    private Point startMouse;
    private long dragGeneration,dragRevision;
    private Runnable draftChanged=()->{};
    public void draftChanged(Runnable action){draftChanged=action;}
    private String tool="Move";
    private boolean panning;
    private final JComboBox<String> tools=new JComboBox<>(new String[]{"Move","Resize","Rotate"});
    private final JCheckBox snap=new JCheckBox("Snap 8",true);

    public GameUiDesigner(Bridge.DocumentKey identity,Supplier<Bridge.Reply> latest,Commands commands){
        this.identity=identity;this.latest=latest;this.commands=commands;
        canvas=identity.kind()==3?new NativeViewport():null;
        root.setMinimumSize(new Dimension(0,0));root.setPreferredSize(new Dimension(640,480));root.setFocusable(true);root.addFocusListener(new FocusAdapter(){public void focusGained(FocusEvent e){if(canvas!=null)canvas.requestFocusInWindow();else flowCanvas.requestFocusInWindow();}});
        propertyForm.setLayout(new BoxLayout(propertyForm,BoxLayout.Y_AXIS));inspector.setMinimumSize(new Dimension(0,0));inspector.add(Theme.inspectorScroll(propertyForm));
        var bar=Theme.actionRows();bar.add(button("Fit",()->{zoom=1;panX=panY=0;selectionOverlay();}));bar.add(tools);tools.addActionListener(e->tool=Objects.toString(tools.getSelectedItem()));bar.add(snap);
        var profile=new JComboBox<>(new String[]{"1920 × 1080","1280 × 720","1600 × 1000"});profile.addActionListener(e->{if(updating)return;String[] sizes={"1920,1080,0","1280,720,0","1600,1000,0"};submit("profile",sizes[profile.getSelectedIndex()]);});if(identity.kind()==3)bar.add(profile);
        var preview=new JComboBox<>(new String[]{"Mock Preview","Live Play"});preview.addActionListener(e->{livePreview=preview.getSelectedIndex()==1;mock=!livePreview;inspect();applyFrame();});if(identity.kind()==3)bar.add(preview);
        bar.add(button("Undo",()->global(7)));bar.add(button("Redo",()->global(8)));bar.add(button("Save",()->global(6)));
        if(identity.kind()==4)bar.add(button("Use for Play",()->submit("use")));
        status.setName("ui.document.status");status.setPreferredSize(new Dimension(0,24));
        root.add(bar,BorderLayout.NORTH);status.setBorder(BorderFactory.createEmptyBorder(3,8,3,8));root.add(status,BorderLayout.SOUTH);
        if(canvas!=null){outline.setMinimumSize(new Dimension(0,0));outline.setPreferredSize(new Dimension(230,360));canvas.setMinimumSize(new Dimension(0,0));root.add(canvas);installCanvas();}
        else root.add(new JScrollPane(flowCanvas));
        var literalTreeRenderer=new DefaultTreeCellRenderer();literalTreeRenderer.putClientProperty("html.disable",true);hierarchy.setCellRenderer(literalTreeRenderer);hierarchy.setName("ui.hierarchy");hierarchy.setRootVisible(false);hierarchy.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        hierarchy.addTreeSelectionListener(e->{if(updating)return;selected.clear();var paths=hierarchy.getSelectionPaths();if(paths!=null)for(var path:paths){var object=((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject();if(object instanceof GameUiModel.Widget w)selected.add(w.id());}buildInspector();selectionOverlay();});
        hierarchy.addMouseListener(new MouseAdapter(){private void show(MouseEvent event){if(!event.isPopupTrigger()||document==null)return;var path=hierarchy.getPathForLocation(event.getX(),event.getY());if(path!=null&&!hierarchy.isPathSelected(path))hierarchy.setSelectionPath(path);widgetMenu(40,40).show(hierarchy,event.getX(),event.getY());}public void mousePressed(MouseEvent event){show(event);}public void mouseReleased(MouseEvent event){show(event);}});
        installHierarchyDrag();buildPalette();installKeys(root);installKeys(hierarchy);
        root.addHierarchyListener(e->{if((e.getChangeFlags()&HierarchyEvent.SHOWING_CHANGED)!=0&&root.isShowing())inspect();});
        SwingUtilities.invokeLater(this::inspect);
    }
    public JComponent component(){return root;}
    public JComponent palette(){return palette;}
    public JComponent hierarchy(){return outline;}
    public void activate(){inspect();}
    public JComponent inspector(){return inspector;}
    public JComponent preferredFocus(){return canvas!=null?root:flowCanvas;}
    public NativeViewport viewport(){return canvas;}
    public Bridge.DocumentKey identity(){return identity;}
    public boolean hasDrafts(){return !drafts.isEmpty();}
    public void cancelDrafts(){drafts.clear();updateFields(true);draftChanged.run();}
    private static String id(long id){return Long.toUnsignedString(id);}
    private JButton button(String label,Runnable run){var b=new JButton(label);b.addActionListener(e->run.run());return b;}
    private boolean editable(){var r=latest.get();return !closed&&r!=null&&r.snapshot()!=null&&r.generation()==identity.generation()&&r.snapshot().project()==identity.project()&&!r.snapshot().playing();}
    private void problem(Throwable error){Throwable actual=error;while(actual.getCause()!=null)actual=actual.getCause();status.setText(actual.getMessage());status.setForeground(Theme.ERROR);}
    private CompletableFuture<Bridge.Reply> submit(String action,String...args){
        var reply=latest.get();if(reply==null||reply.snapshot()==null)return CompletableFuture.failedFuture(new IOException("UI disconnected"));
        if(!action.equals("inspect")&&!editable())return CompletableFuture.failedFuture(new IOException("UI authoring is read-only during Play or reconnect"));
        var values=new ArrayList<String>();values.add(action);values.add(id(identity.id()));values.addAll(Arrays.asList(args));
        CompletableFuture<Bridge.Reply> future;
        if(action.equals("inspect"))future=commands.execute(reply.generation(),reply.snapshot().revision(),44,values.toArray(String[]::new));
        else {future=mutationTail.handle((previous,error)->null).thenCompose(ignored->{var current=latest.get();if(current==null||current.generation()!=identity.generation()||current.snapshot()==null||current.snapshot().project()!=identity.project())return CompletableFuture.failedFuture(new IOException("ui.stale_view"));return commands.execute(current.generation(),current.snapshot().revision(),44,values.toArray(String[]::new));});mutationTail=future;}

        future.whenComplete((r,error)->SwingUtilities.invokeLater(()->{if(closed)return;if(error!=null)problem(error);else refresh(r);}));return future;
    }
    private void global(int operation){var r=latest.get();if(r==null||r.snapshot()==null)return;commands.execute(r.generation(),r.snapshot().revision(),operation).whenComplete((v,e)->{if(e!=null)SwingUtilities.invokeLater(()->problem(e));});}
    private void inspect(){if(closed||inspecting)return;var r=latest.get();if(r==null||r.snapshot()==null)return;inspecting=true;requestedRevision=r.snapshot().revision();submit("inspect",mock?"mock":"live").whenComplete((v,e)->SwingUtilities.invokeLater(()->inspecting=false));}
    public void refresh(Bridge.Reply reply){
        if(closed||reply==null||reply.snapshot()==null)return;
        if(reply.generation()!=identity.generation()||reply.snapshot().project()!=identity.project()){status.setText("Project changed — reopen document");return;}
        var incoming=reply.ui();lockForm(propertyForm,!editable());
        if(incoming.document()==identity.id()&&!incoming.model().isEmpty())try{
            dto=incoming;
            if(!appliedModel.equals(dto.model())){appliedModel=dto.model();if(identity.kind()==3)document=GameUiModel.document(dto.model());else flow=GameUiModel.flow(dto.model());refreshTree();if(!editors.values().stream().anyMatch(Component::hasFocus))buildInspector();flowCanvas.repaint();}
            else updateFields();
            applyFrame();
            var firstError=dto.problems().stream().filter(p->p.startsWith("Error ")).findFirst();
            status.setForeground(firstError.isPresent()?Theme.ERROR:dto.problems().isEmpty()?Theme.SECONDARY:Theme.WARNING);
            status.setText(firstError.orElseGet(()->dto.problems().isEmpty()?(reply.snapshot().playing()?"Authoring locked during Play":"Native document · drag commits one Undo step"):dto.problems().getFirst()));
            status.setToolTipText(dto.problems().isEmpty()?null:String.join(" · ",dto.problems()));
        }catch(Exception e){problem(e);}
        else if(root.isShowing()&&(document==null&&flow==null||reply.snapshot().revision()!=requestedRevision))inspect();
    }
    private static void lockForm(Container container,boolean lock){for(Component child:container.getComponents()){if(child instanceof JComponent component){Object previous=component.getClientProperty("ui.enabledBeforePlay");if(lock&&previous==null){component.putClientProperty("ui.enabledBeforePlay",component.isEnabled());component.setEnabled(false);}else if(!lock&&previous instanceof Boolean enabled){component.setEnabled(enabled);component.putClientProperty("ui.enabledBeforePlay",null);}}if(child instanceof Container nested)lockForm(nested,lock);}}
    private void applyFrame(){
        if(canvas==null||document==null||closed)return;var reply=latest.get();if(reply==null||reply.snapshot()==null)return;
        String frame=livePreview?dto.live():dto.preview();if(frame.isEmpty())return;
        String base=reply.snapshot().storage()==2?Path.of(reply.snapshot().path()).getParent().toString():"";
        if(!base.isEmpty())canvas.projectScene(base,List.of());canvas.gameUi(base,frame);selectionOverlay();
    }
    private void refreshTree(){
        if(document==null)return;updating=true;Point old=outline.getViewport().getViewPosition();var expanded=new HashSet<Long>();for(int row=0;row<hierarchy.getRowCount();row++)if(hierarchy.isExpanded(row)){var path=hierarchy.getPathForRow(row);if(path!=null&&path.getLastPathComponent() instanceof DefaultMutableTreeNode node&&node.getUserObject() instanceof GameUiModel.Widget value)expanded.add(value.id());}
        var nodes=new LinkedHashMap<Long,DefaultMutableTreeNode>();for(var w:document.widgets())nodes.put(w.id(),new DefaultMutableTreeNode(w));
        int draftCount=drafts.size();drafts.keySet().removeIf(token->!nodes.containsKey(Long.parseUnsignedLong(token.substring(0,token.indexOf(':')))));if(drafts.size()!=draftCount)draftChanged.run();
        var rootNode=new DefaultMutableTreeNode("UI");for(var w:document.widgets()){var parent=nodes.get(w.parent());if(parent==null)rootNode.add(nodes.get(w.id()));else parent.add(nodes.get(w.id()));}
        hierarchy.setModel(new DefaultTreeModel(rootNode));for(var entry:nodes.entrySet())if(!treeReady||expanded.contains(entry.getKey()))hierarchy.expandPath(new TreePath(entry.getValue().getPath()));treeReady=true;
        selected.removeIf(value->!nodes.containsKey(value));if(selected.isEmpty()&&document.widgets().size()>1)selected.add(document.widgets().getLast().id());
        hierarchy.setSelectionPaths(selected.stream().map(nodes::get).filter(Objects::nonNull).map(n->new TreePath(n.getPath())).toArray(TreePath[]::new));outline.getViewport().setViewPosition(old);updating=false;
    }
    private GameUiModel.Widget widget(){return document==null?null:document.widgets().stream().filter(w->selected.contains(w.id())).findFirst().orElse(null);}
    private void select(long value,boolean add){if(!add)selected.clear();if(value!=0){if(add&&!selected.add(value))selected.remove(value);else selected.add(value);}refreshTree();buildInspector();selectionOverlay();}
    private void selectionOverlay(){if(canvas==null)return;var values=new double[]{delta[0],delta[1],delta[2],delta[3],delta[4],zoom,panX,panY};canvas.uiSelection(selected.stream().mapToLong(Long::longValue).toArray(),values);}
    private String selectedIds(){return selected.stream().map(GameUiDesigner::id).reduce((a,b)->a+","+b).orElse("");}
    private void shortcut(String action){if(action.equals("paste")){if(document!=null)submit("paste",id(widget()!=null&&Set.of(0,1,10,11,12,13).contains(widget().kind())?widget().id():widget()!=null?widget().parent():document.root()));return;}if(selected.isEmpty())return;submit(action,selectedIds());}
    private void installKeys(JComponent component){
        for(var pair:new String[][]{{"control C","copy"},{"control X","cut"},{"control V","paste"},{"control D","duplicate"},{"DELETE","delete"}}){component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(pair[0]),pair[1]);component.getActionMap().put(pair[1],new AbstractAction(){private static final long serialVersionUID=1L;public void actionPerformed(ActionEvent e){var owner=KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();if(owner instanceof javax.swing.text.JTextComponent)return;shortcut(pair[1]);}});}
    }
    private void buildPalette(){
        if(identity.kind()==4){
            var entries=new JPanel();entries.setLayout(new BoxLayout(entries,BoxLayout.Y_AXIS));
            var screen=button("Add Screen…",this::addScreen);screen.setName("ui.flow.add-screen");entries.add(screen);
            var transition=button("Add Transition…",this::addTransition);transition.setName("ui.flow.add-transition");entries.add(transition);
            entries.add(new JLabel("Screens reference existing UI Documents."));palette.add(Theme.inspectorScroll(entries));return;
        }
        var rootNode=new DefaultMutableTreeNode("Widgets");
        for(var category:new int[][]{{1,10,11,12,13},{2,3,5},{4,6,7,8,9},{14}}){var branch=new DefaultMutableTreeNode(category[0]==1?"Layout":category[0]==2?"Display":category[0]==4?"Controls":"Reusable");rootNode.add(branch);for(int kind:category)branch.add(new DefaultMutableTreeNode(kind));}
        var tree=new JTree(rootNode);tree.setName("ui.palette.tree");tree.setRootVisible(false);tree.setCellRenderer(new DefaultTreeCellRenderer(){private static final long serialVersionUID=1L;public Component getTreeCellRendererComponent(JTree owner,Object value,boolean selected,boolean expanded,boolean leaf,int row,boolean focus){super.getTreeCellRendererComponent(owner,value,selected,expanded,leaf,row,focus);if(value instanceof DefaultMutableTreeNode n&&n.getUserObject() instanceof Integer kind)setText(GameUiModel.KINDS[kind]);return this;}});
        var actions=Theme.actionRows();var add=button("Add Widget",()->{if(paletteKind>=0)addWidget(paletteKind,40,40);});add.setName("ui.palette.add");actions.add(add);
        tree.addTreeSelectionListener(e->{var node=tree.getLastSelectedPathComponent();paletteKind=node instanceof DefaultMutableTreeNode n&&n.getUserObject() instanceof Integer kind?kind:-1;add.setEnabled(paletteKind>=0);});
        tree.addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){if(e.getClickCount()!=2)return;var path=tree.getPathForLocation(e.getX(),e.getY());if(path!=null&&path.getLastPathComponent() instanceof DefaultMutableTreeNode node&&node.getUserObject() instanceof Integer kind)addWidget(kind,40,40);}});
        tree.setDragEnabled(true);tree.setTransferHandler(new TransferHandler(){private static final long serialVersionUID=1L;public int getSourceActions(JComponent c){return paletteKind>=0?COPY:NONE;}protected Transferable createTransferable(JComponent c){return paletteKind>=0?new StringSelection("EPUI-WIDGET:"+paletteKind):null;}});
        palette.add(new JScrollPane(tree));palette.add(actions,BorderLayout.SOUTH);
    }
    private void addWidget(int kind,double x,double y){if(document==null){status.setText("Loading native UI document — retry after it opens");inspect();return;}var selected=widget();long parent=selected!=null&&Set.of(0,1,10,11,12,13).contains(selected.kind())?selected.id():selected==null?document.root():selected.parent();submit("add",Integer.toString(kind),id(parent),Double.toString(x),Double.toString(y));}
    private record HierarchyDrag(long generation,long project,long document,long revision,String ids){}
    private static final DataFlavor HIERARCHY_FLAVOR=new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType+";class="+HierarchyDrag.class.getName(),"UI hierarchy");
    private void installHierarchyDrag(){
        hierarchy.setDragEnabled(true);hierarchy.setDropMode(DropMode.ON);hierarchy.setTransferHandler(new TransferHandler(){private static final long serialVersionUID=1L;
            public int getSourceActions(JComponent c){return MOVE;}
            protected Transferable createTransferable(JComponent c){var reply=latest.get();var value=new HierarchyDrag(identity.generation(),identity.project(),identity.id(),reply.snapshot().revision(),selectedIds());return new Transferable(){public DataFlavor[] getTransferDataFlavors(){return new DataFlavor[]{HIERARCHY_FLAVOR};}public boolean isDataFlavorSupported(DataFlavor f){return HIERARCHY_FLAVOR.equals(f);}public Object getTransferData(DataFlavor f)throws UnsupportedFlavorException{if(!isDataFlavorSupported(f))throw new UnsupportedFlavorException(f);return value;}};}
            public boolean canImport(TransferSupport support){return editable()&&support.isDrop()&&support.isDataFlavorSupported(HIERARCHY_FLAVOR);}
            public boolean importData(TransferSupport support){if(!canImport(support))return false;try{var value=(HierarchyDrag)support.getTransferable().getTransferData(HIERARCHY_FLAVOR);var current=latest.get();var target=(JTree.DropLocation)support.getDropLocation();if(value.generation()!=identity.generation()||value.project()!=identity.project()||value.document()!=identity.id()||value.revision()!=current.snapshot().revision()||target.getPath()==null)return false;var node=(DefaultMutableTreeNode)target.getPath().getLastPathComponent();if(!(node.getUserObject() instanceof GameUiModel.Widget w))return false;submit("reparent",value.ids(),id(w.id()));return true;}catch(Exception e){problem(e);return false;}}
        });
    }
    private void installCanvas(){
        var mouse=new MouseAdapter(){
            public void mousePressed(MouseEvent e){canvas.requestFocusInWindow();if(e.isPopupTrigger()){popup(e);return;}panning=SwingUtilities.isMiddleMouseButton(e);startMouse=e.getPoint();if(panning)return;var current=latest.get();dragGeneration=current==null?0:current.generation();dragRevision=current==null||current.snapshot()==null?0:current.snapshot().revision();start=canvas.uiPoint(e.getX(),e.getY());long hit=canvas.uiPick(e.getX(),e.getY(),true);if(!selected.contains(hit)||e.isControlDown())select(hit,e.isControlDown());}
            public void mouseDragged(MouseEvent e){if(startMouse==null)return;if(panning){panX+=(e.getX()-startMouse.x)/(double)Math.max(1,canvas.getWidth());panY+=(e.getY()-startMouse.y)/(double)Math.max(1,canvas.getHeight());startMouse=e.getPoint();selectionOverlay();return;}if(start==null)return;var point=canvas.uiPoint(e.getX(),e.getY());double dx=point[0]-start[0],dy=point[1]-start[1];delta=tool.equals("Resize")?new double[]{0,0,dx,dy,0}:tool.equals("Rotate")?new double[]{0,0,0,0,dx*.3}:new double[]{dx,dy,0,0,0};selectionOverlay();}
            public void mouseReleased(MouseEvent e){if(e.isPopupTrigger()){popup(e);return;}if(start!=null&&!panning&&Arrays.stream(delta).anyMatch(n->n!=0)&&!selected.isEmpty())commands.execute(dragGeneration,dragRevision,44,"gesture",id(identity.id()),selectedIds(),delta[0]+","+delta[1]+","+delta[2]+","+delta[3]+","+delta[4]+","+(snap.isSelected()?8:0)).whenComplete((reply,error)->SwingUtilities.invokeLater(()->{if(error!=null)problem(error);}));start=null;startMouse=null;panning=false;delta=new double[5];selectionOverlay();}
            public void mouseWheelMoved(MouseWheelEvent e){zoom=Math.clamp(zoom*Math.pow(1.1,-e.getPreciseWheelRotation()),.1,8);selectionOverlay();e.consume();}
        };canvas.addMouseListener(mouse);canvas.addMouseMotionListener(mouse);canvas.addMouseWheelListener(mouse);
        canvas.addKeyListener(new KeyAdapter(){public void keyPressed(KeyEvent e){if(e.getKeyCode()==KeyEvent.VK_ESCAPE){start=null;delta=new double[5];selectionOverlay();e.consume();return;}String action=e.getKeyCode()==KeyEvent.VK_DELETE?"delete":e.isControlDown()?switch(e.getKeyCode()){case KeyEvent.VK_C->"copy";case KeyEvent.VK_X->"cut";case KeyEvent.VK_V->"paste";case KeyEvent.VK_D->"duplicate";default->null;}:null;if(action!=null){shortcut(action);e.consume();}}});
        new DropTarget(canvas,DnDConstants.ACTION_COPY,new DropTargetAdapter(){public void dragOver(DropTargetDragEvent e){if(editable())e.acceptDrag(DnDConstants.ACTION_COPY);else e.rejectDrag();}public void drop(DropTargetDropEvent e){try{if(!editable()){e.rejectDrop();return;}e.acceptDrop(DnDConstants.ACTION_COPY);var t=e.getTransferable();var point=canvas.uiPoint(e.getLocation().x,e.getLocation().y);if(t.isDataFlavorSupported(DataFlavor.stringFlavor)){String text=(String)t.getTransferData(DataFlavor.stringFlavor);if(text.startsWith("EPUI-WIDGET:")){addWidget(Integer.parseInt(text.substring(12)),point[0],point[1]);e.dropComplete(true);return;}}
            var asset=UiPanels.uiResource(t,latest.get());long target=canvas.uiPick(e.getLocation().x,e.getLocation().y,true);if(asset!=null&&target!=0){String path=asset.path().toLowerCase(Locale.ROOT);submit("set",id(target),path.endsWith(".ttf")||path.endsWith(".otf")?"font":"image",id(asset.id()));e.dropComplete(true);}else e.dropComplete(false);
        }catch(Exception error){problem(error);e.dropComplete(false);}}});
    }
    private JPopupMenu widgetMenu(double x,double y){var menu=new JPopupMenu();var add=new JMenu("Add");for(int kind=1;kind<GameUiModel.KINDS.length;kind++){final int type=kind;var item=new JMenuItem(GameUiModel.KINDS[kind]);item.addActionListener(e->addWidget(type,x,y));add.add(item);}add.setEnabled(editable());menu.add(add);for(String action:List.of("copy","cut","paste","duplicate","delete","group","ungroup")){var item=new JMenuItem(action);item.setEnabled(editable());item.addActionListener(e->shortcut(action));menu.add(item);}var align=new JMenu("Align");for(String mode:List.of("left","center","top","middle")){var item=new JMenuItem(mode);item.addActionListener(e->submit("align",selectedIds(),mode));align.add(item);}menu.add(align);return menu;}
    private void popup(MouseEvent event){var point=canvas.uiPoint(event.getX(),event.getY());widgetMenu(point[0],point[1]).show(canvas,event.getX(),event.getY());}
    private void section(String title){
        sectionBody=new JPanel();sectionBody.setLayout(new BoxLayout(sectionBody,BoxLayout.Y_AXIS));
        String key=identity.kind()+":"+(widget()==null?-1:widget().kind())+":"+title;
        propertyForm.add(Theme.section(title,sectionBody,!collapsedSections.contains(key),open->{if(open)collapsedSections.remove(key);else collapsedSections.add(key);}));
    }
    private void row(String label,JComponent control){var panel=new JPanel(new BorderLayout(6,2));panel.setBorder(BorderFactory.createEmptyBorder(2,8,2,8));panel.add(new JLabel(label),BorderLayout.NORTH);panel.add(control);panel.setAlignmentX(Component.LEFT_ALIGNMENT);panel.setMaximumSize(new Dimension(Integer.MAX_VALUE,control instanceof JScrollPane?100:65));sectionBody.add(panel);}
    private void field(String key,String label,String value){boolean color=Set.of("background","foreground","border","hover","pressed","disabled","focus").contains(key);var text=new JTextField(color?String.format("#%08X",Long.parseUnsignedLong(value)):value);text.setName("ui.field."+key);text.setMinimumSize(new Dimension(0,24));editors.put(key,text);row(label,text);text.getDocument().addDocumentListener(new DocumentListener(){private void changed(){if(!updating){drafts.put(id(formWidget)+":"+key,text.getText());draftChanged.run();}}public void insertUpdate(DocumentEvent e){changed();}public void removeUpdate(DocumentEvent e){changed();}public void changedUpdate(DocumentEvent e){changed();}});text.addActionListener(e->commit(key));text.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"ui.revert");text.getActionMap().put("ui.revert",new AbstractAction(){private static final long serialVersionUID=1L;public void actionPerformed(ActionEvent e){drafts.remove(id(formWidget)+":"+key);updateFields(true);draftChanged.run();}});}
    private CompletableFuture<Bridge.Reply> commit(String key){return commitField(formWidget,key);}
    private CompletableFuture<Bridge.Reply> commitField(long widget,String key){
        String token=id(widget)+":"+key,value=drafts.get(token);if(value==null)return CompletableFuture.completedFuture(latest.get());
        return submit("set",id(widget),key,value).whenComplete((r,e)->SwingUtilities.invokeLater(()->{if(e==null&&Objects.equals(drafts.get(token),value))drafts.remove(token);var field=widget==formWidget?editors.get(key):null;if(field!=null)field.setBorder(e==null?UIManager.getBorder("TextField.border"):BorderFactory.createLineBorder(Theme.ERROR));draftChanged.run();}));
    }
    public CompletableFuture<Void> commitDrafts(){CompletableFuture<Void> result=mutationTail.handle((r,e)->null);for(String token:List.copyOf(drafts.keySet())){int colon=token.indexOf(':');long widget=Long.parseUnsignedLong(token.substring(0,colon));String key=token.substring(colon+1);result=result.thenCompose(v->commitField(widget,key).thenAccept(ignored->{}));}return result;}
    private void updateFields(){updateFields(false);}
    private void updateFields(boolean includeFocused){var w=widget();if(w==null)return;updating=true;try{for(var entry:editors.entrySet())if(!drafts.containsKey(id(w.id())+":"+entry.getKey())&&(includeFocused||!entry.getValue().hasFocus())){entry.getValue().setText(Set.of("background","foreground","border","hover","pressed","disabled","focus").contains(entry.getKey())?String.format("#%08X",Long.parseUnsignedLong(w.get(entry.getKey()))):w.get(entry.getKey()));entry.getValue().setBorder(UIManager.getBorder("TextField.border"));}}finally{updating=false;}}
    private void setMany(String... pairs){if(widget()==null)return;var encoded=new StringBuilder();for(int i=0;i<pairs.length;i+=2)encoded.append(pairs[i]).append(' ').append('"').append(pairs[i+1].replace("\\","\\\\").replace("\"","\\\"")).append('"').append(' ');submit("properties",id(widget().id()),encoded.toString());}
    private void set(String key,String value){if(widget()!=null)submit("set",id(widget().id()),key,value);}
    private <T> void choose(String label,List<T> choices,Consumer<T> selected){choose(label,choices,null,selected);}
    private <T> void choose(String label,List<T> choices,T current,Consumer<T> selected){
        var combo=new JComboBox<T>();combo.setName("ui.choice."+label);combo.addItem(null);for(T item:choices)combo.addItem(item);
        combo.setRenderer(new DefaultListCellRenderer(){private static final long serialVersionUID=1L;{putClientProperty("html.disable",true);}public Component getListCellRendererComponent(JList<?> owner,Object value,int index,boolean selected,boolean focused){return super.getListCellRendererComponent(owner,value==null?"None / choose…":value instanceof Bridge.Document d?d.name():value instanceof Bridge.Asset a?Path.of(a.path()).getFileName().toString():value,index,selected,focused);}});
        combo.setSelectedItem(current);combo.addActionListener(e->{if(!updating&&combo.getSelectedIndex()>0)selected.accept(combo.getItemAt(combo.getSelectedIndex()));});row(label,combo);
    }
    private void pickMode(GameUiModel.Widget w,String label,String key,List<String> values){int index=Integer.parseInt(w.get(key));choose(label,values,index>=0&&index<values.size()?values.get(index):null,v->set(key,Integer.toString(values.indexOf(v))));}
    private long effectiveAsset(GameUiModel.Widget widget,boolean font){
        try{if(!dto.preview().isEmpty())for(var node:GameUiModel.frame(dto.preview()).nodes())if(node.document()==identity.id()&&node.widget()==widget.id())return font?node.font():node.image();}catch(IOException error){problem(error);}
        String key=font?"font":"image";return GameUiModel.unsigned(widget.get(key).equals("0")?widget.get(font?"appearanceFont":"appearanceImage"):widget.get(key));
    }
    private void buildInspector(){
        var w=widget();formWidget=w==null?0:w.id();editors.clear();propertyForm.removeAll();sectionBody=propertyForm;
        if(identity.kind()==4){buildFlowInspector();propertyForm.revalidate();propertyForm.repaint();return;}
        if(w==null){section("Select a widget in Canvas or hierarchy");propertyForm.revalidate();propertyForm.repaint();return;}
        int kind=w.kind();boolean text=Set.of(2,4,7,8,9).contains(kind),control=Set.of(4,6,7,8,9).contains(kind),image=Set.of(1,3,4,5,6,7,8,9,14).contains(kind),container=Set.of(0,1,10,11,12,13).contains(kind);
        section(GameUiModel.KINDS[kind]);field("name","Name",w.get("name"));
        for(String key:List.of("visible","enabled","clip","blocksInput")){var check=new JCheckBox(key,w.get(key).equals("1"));check.addActionListener(e->set(key,check.isSelected()?"1":"0"));row("",check);}
        section("Layout / anchors");for(String key:List.of("x","y","width","height","rotation","anchorMinX","anchorMinY","anchorMaxX","anchorMaxY","minWidth","minHeight","maxWidth","maxHeight","order","opacity"))field(key,key,w.get(key));
        pickMode(w,"Size mode","sizeMode",List.of("Fixed","Stretch","Content"));
        if(kind!=0)choose("Parent",document.widgets().stream().filter(v->v.id()!=w.id()).toList(),document.widgets().stream().filter(v->v.id()==w.parent()).findFirst().orElse(null),p->set("parent",id(p.id())));
        section("Pivot · normalized 0–1");field("pivotX","Pivot X · left 0 / center 0.5 / right 1",w.get("pivotX"));field("pivotY","Pivot Y · top 0 / center 0.5 / bottom 1",w.get("pivotY"));
        if(container){section("Children layout");field("padding","Padding",w.get("padding"));if(Set.of(11,12,13).contains(kind))field("spacing","Spacing",w.get("spacing"));if(kind==13)field("columns","Columns",w.get("columns"));if(kind==10)pickMode(w,"Scroll axis","imageMode",List.of("Vertical","Horizontal"));}
        if(text){section("Text");for(String key:List.of("text","accessibility","localization","fontSize"))field(key,key,w.get(key));pickMode(w,"Text alignment","textAlign",List.of("Left","Center","Right"));pickMode(w,"Text overflow","textOverflow",List.of("Wrap","Clip","Ellipsis"));}
        if(Set.of(5,6,7,8,9).contains(kind)){section("Control value");if(Set.of(5,6).contains(kind))for(String key:List.of("minimum","maximum","value","step"))field(key,key,w.get(key));if(kind==7)field("value","Checked (0 / 1)",w.get("value"));if(kind==8){field("options","Options (separate with |)",w.get("options").replace("\n","|"));field("value","Selected index",w.get("value"));}if(kind==9){field("options","Placeholder",w.get("options"));field("maxLength","Maximum length",w.get("maxLength"));}if(kind==5)pickMode(w,"Fill direction","imageMode",List.of("Horizontal","Vertical"));}
        section("Binding");choose("Native Schema field",dto.bindings(),dto.bindings().stream().filter(b->b.encoded().equals(w.get("bindingPlacement")+","+w.get("bindingNode")+","+w.get("bindingComponent")+","+w.get("bindingPart")+":"+w.get("bindingField"))).findFirst().orElse(null),b->set("binding",b.encoded()));row("",button("Clear Binding",()->set("clearBinding","1")));pickMode(w,"Binding target","bindingTarget",List.of("Auto","Text","Value","Visible","Enabled"));
        if(w.get("bindingField").startsWith("@graph:")){var scopes=new LinkedHashMap<Long,Bridge.UiBinding>();for(var binding:dto.bindings())if(binding.placement()!=0)scopes.putIfAbsent(binding.placement(),binding);choose("Graph binding Entity scope",List.copyOf(scopes.values()),b->set("binding",id(b.placement())+","+w.get("bindingNode")+","+w.get("bindingComponent")+","+w.get("bindingPart")+":"+w.get("bindingField")));}
        if(kind==5)choose("Progress maximum",dto.bindings().stream().filter(b->b.kind()<2).toList(),b->set("maximumBinding",b.encoded()));
        if(control&&kind!=4){var twoWay=new JCheckBox("Two-way runtime field",w.get("twoWay").equals("1"));twoWay.addActionListener(e->set("twoWay",twoWay.isSelected()?"1":"0"));row("",twoWay);}
        if(control){section("Action");pickMode(w,"OnClick / OnChange","action",List.of(GameUiModel.ACTIONS));int action=Integer.parseInt(w.get("action"));
            var screens=new ArrayList<GameUiModel.Screen>();for(String encoded:dto.flows())try{var candidate=GameUiModel.flow(encoded);if(candidate.id()==dto.entryFlow())screens.addAll(candidate.screens());}catch(IOException error){problem(error);}
            if(action==1||action==2)choose("Target Screen",screens,screens.stream().filter(v->id(v.id()).equals(w.get("targetScreen"))).findFirst().orElse(null),v->set("targetScreen",id(v.id())));
            var scopes=new LinkedHashMap<Long,Bridge.UiBinding>();for(var b:dto.bindings())if(b.placement()!=0)scopes.putIfAbsent(b.placement(),b);
            if(action>=8)choose("Live Entity scope",List.copyOf(scopes.values()),scopes.get(GameUiModel.unsigned(w.get("targetPlacement"))),v->set("targetPlacement",id(v.placement())));
            if(action==8)choose("Graph / C# route",dto.events(),dto.events().stream().filter(v->v.placement()==GameUiModel.unsigned(w.get("targetPlacement"))&&w.get("event").equals("event:"+id(v.id()))).findFirst().orElse(null),v->setMany("targetPlacement",id(v.placement()),"event","event:"+id(v.id()),"action","8"));
            if(action==9)choose("Native operation",dto.operations(),dto.operations().stream().filter(v->v.id().equals(w.get("event"))).findFirst().orElse(null),v->setMany("event",v.id(),"action","9"));
            if(action==11)choose("UI Signal",dto.signals(),dto.signals().stream().filter(v->v.name().equals(w.get("event"))).findFirst().orElse(null),v->setMany("event",v.name(),"action","11"));
            if(action>=8)field("argument","Argument / purchase cost",w.get("argument"));
            var reply=latest.get();if(action==10&&reply!=null&&reply.snapshot()!=null)choose("Purchase Prefab",reply.snapshot().documents().stream().filter(d->d.kind()==1).toList(),reply.snapshot().documents().stream().filter(d->d.kind()==1&&id(d.id()).equals(w.get("targetPrefab"))).findFirst().orElse(null),d->setMany("targetPrefab",id(d.id()),"action","10"));
        }
        var reply=latest.get();if(image||text){section("Assets");if(reply!=null&&reply.snapshot()!=null){var assets=reply.snapshot().assets().stream().filter(a->!a.trashed()).toList();
            if(image){long assignedImage=effectiveAsset(w,false);var images=assets.stream().filter(UiPanels::texture).toList();choose("Image",images,images.stream().filter(a->a.id()==assignedImage).findFirst().orElse(null),v->set("image",id(v.id())));row("",button("Clear Image",()->set("image","0")));choose("Sprite Region",dto.regions().stream().filter(r->r.image()==GameUiModel.unsigned(w.get("image"))).toList(),r->set("region",id(r.id())));row("",button("Whole image",()->set("region","0")));}
            if(text){long assignedFont=effectiveAsset(w,true);var fonts=assets.stream().filter(a->a.path().toLowerCase(Locale.ROOT).endsWith(".ttf")||a.path().toLowerCase(Locale.ROOT).endsWith(".otf")).toList();choose("Font (TTF / OTF)",fonts,fonts.stream().filter(a->a.id()==assignedFont).findFirst().orElse(null),v->set("font",id(v.id())));row("",button("Clear Font",()->set("font","0")));}}
            if(kind==3||kind==14)pickMode(w,"Image fit","imageMode",List.of("Contain","Fill","Stretch","Nine Slice"));
        }
        section("Appearance / shared style");choose("Style",document.styles(),document.styles().stream().filter(v->id(v.id()).equals(w.get("style"))).findFirst().orElse(null),v->setMany("style",id(v.id()),"styleOverride","0"));row("",button("Create Style…",()->{String name=JOptionPane.showInputDialog(root,"Style name","Style");if(name!=null)submit("style-add",name);}));
        field("background","Background (#AARRGGBB)",w.get("background"));field("radius","Corner radius",w.get("radius"));
        if(text||image||kind==5||kind==6)field("foreground","Foreground (#AARRGGBB)",w.get("foreground"));field("border","Border (#AARRGGBB)",w.get("border"));
        if(control)for(String key:List.of("hover","pressed","disabled","focus"))field(key,key+" (#AARRGGBB)",w.get(key));choose("Edit shared style",document.styles(),this::editStyle);
        if(kind==14){section("Reusable widget");choose("Link template",dto.templates().stream().filter(t->t.document()!=identity.id()).toList(),t->setMany("templateDocument",id(t.document()),"templateWidget",id(t.widget())));row("",button("Clear template",()->setMany("templateDocument","0","templateWidget","0")));}
        if(!drafts.isEmpty()){updating=true;for(var d:drafts.entrySet())if(d.getKey().startsWith(id(formWidget)+":")){String key=d.getKey().substring(d.getKey().indexOf(':')+1);if(editors.containsKey(key))editors.get(key).setText(d.getValue());}updating=false;}
        lockForm(propertyForm,!editable());propertyForm.revalidate();propertyForm.repaint();
    }
    private void buildFlowInspector(){
        if(flow==null){section("Loading UI Flow");return;}
        section("UI Flow");choose("Entry Screen",flow.screens(),flow.screens().stream().filter(s->s.id()==flow.entry()).findFirst().orElse(null),s->submit("entry",id(s.id())));
        var screen=flow.screens().stream().filter(s->s.id()==selectedScreen).findFirst().orElse(null);
        if(screen!=null){section("Selected screen");row("Name",new JLabel(screen.name()));choose("UI Document",latest.get().snapshot().documents().stream().filter(d->d.kind()==3).toList(),latest.get().snapshot().documents().stream().filter(d->d.id()==screen.document()).findFirst().orElse(null),d->submit("screen-set",id(screen.id()),"document",id(d.id())));var modal=new JCheckBox("Modal / blocks gameplay",screen.modal());modal.addActionListener(e->submit("screen-set",id(screen.id()),"modal",modal.isSelected()?"1":"0"));row("",modal);row("",button("Edit screen…",()->editScreen(screen)));row("",button("Delete screen",()->submit("delete",id(screen.id()))));}
        else {section("Selection");row("",new JLabel("Select a screen on the Flow canvas."));}
        section("Transitions");choose("Delete Transition",flow.transitions(),t->submit("delete",id(t.id())));lockForm(propertyForm,!editable());
    }
    private record StyleAsset(Bridge.Asset asset){public String toString(){return asset==null?"None":Path.of(asset.path()).getFileName().toString();}}
    private void editStyle(GameUiModel.Style style){
        String[] keys={"name","font","image","fontSize","radius","padding","spacing","background","foreground","border","hover","pressed","disabled","focus"};String key=(String)JOptionPane.showInputDialog(root,"Shared property","Style",JOptionPane.PLAIN_MESSAGE,null,keys,keys[0]);if(key==null)return;
        if(key.equals("font")||key.equals("image")){
            var reply=latest.get();if(reply==null||reply.snapshot()==null)return;
            var assets=new ArrayList<StyleAsset>();assets.add(new StyleAsset(null));reply.snapshot().assets().stream().filter(a->!a.trashed()).filter(a->key.equals("image")?UiPanels.texture(a):a.path().toLowerCase(Locale.ROOT).endsWith(".ttf")||a.path().toLowerCase(Locale.ROOT).endsWith(".otf")).map(StyleAsset::new).forEach(assets::add);
            Object chosen=JOptionPane.showInputDialog(root,"Shared "+key,"Style",JOptionPane.PLAIN_MESSAGE,null,assets.toArray(),assets.getFirst());if(chosen instanceof StyleAsset asset)submit("style-set",id(style.id()),key,id(asset.asset()==null?0:asset.asset().id()));return;
        }
        String value=JOptionPane.showInputDialog(root,"New "+key);if(value!=null)submit("style-set",id(style.id()),key,value);
    }
    private void addScreen(){var r=latest.get();if(r==null||r.snapshot()==null)return;var choices=r.snapshot().documents().stream().filter(d->d.kind()==3).toList();if(choices.isEmpty()){status.setText("Create a UI Document in Project Explorer first");return;}chooseDocument("UI Document",choices,doc->{String name=JOptionPane.showInputDialog(root,"Screen name",doc.name());if(name!=null)submit("screen",id(doc.id()),name,JOptionPane.showConfirmDialog(root,"Modal screen / blocks gameplay?","Screen",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION?"1":"0");});}

    private void editScreen(GameUiModel.Screen screen){String[] keys={"name","document","modal","Delete Screen"};String key=(String)JOptionPane.showInputDialog(root,"Property","Screen",JOptionPane.PLAIN_MESSAGE,null,keys,keys[0]);if(key==null)return;if(key.equals("Delete Screen")){submit("delete",id(screen.id()));return;}if(key.equals("document")){var r=latest.get();if(r==null)return;chooseDocument("UI Document",r.snapshot().documents().stream().filter(d->d.kind()==3).toList(),d->submit("screen-set",id(screen.id()),key,id(d.id())));return;}String value=JOptionPane.showInputDialog(root,key,key.equals("modal")?(screen.modal()?"1":"0"):screen.name());if(value!=null)submit("screen-set",id(screen.id()),key,value);}
    private record DocumentChoice(Bridge.Document value){public String toString(){return value.name();}}
    private void chooseDocument(String title,List<Bridge.Document> choices,Consumer<Bridge.Document> use){var items=choices.stream().map(DocumentChoice::new).toArray();var value=JOptionPane.showInputDialog(root,title,title,JOptionPane.PLAIN_MESSAGE,null,items,items.length==0?null:items[0]);if(value instanceof DocumentChoice item)use.accept(item.value());}

    private void addTransition(){if(flow==null||flow.screens().isEmpty())return;
        var source=new JComboBox<>(flow.screens().toArray(GameUiModel.Screen[]::new));var target=new JComboBox<>(flow.screens().toArray(GameUiModel.Screen[]::new));
        var event=new JComboBox<>(new String[]{"ButtonClick","GameStarted","OnEnter","OnExit","GamePaused","GameResumed","PlayerDied","WaveCompleted","Signal"});
        var widget=new JComboBox<>(dto.templates().toArray(Bridge.UiTemplate[]::new));var custom=new JTextField();var scope=new JComboBox<Bridge.UiBinding>();scope.addItem(null);var scopeIds=new HashSet<Long>();for(var binding:dto.bindings())if(binding.placement()!=0&&scopeIds.add(binding.placement()))scope.addItem(binding);var predicate=new JComboBox<Bridge.UiBinding>();predicate.addItem(null);for(var binding:dto.bindings())predicate.addItem(binding);
        var action=new JComboBox<>(new String[]{"Go To Screen","Push Overlay","Back"});var panel=new JPanel(new GridLayout(0,1,4,4));for(JComponent c:List.of(new JLabel("Source"),source,new JLabel("Target"),target,new JLabel("Event"),event,new JLabel("Widget (ButtonClick)"),widget,new JLabel("Signal name"),custom,new JLabel("Entity scope (optional)"),scope,new JLabel("Optional native predicate field"),predicate,action))panel.add(c);
        if(JOptionPane.showConfirmDialog(root,panel,"Add Transition",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        var from=(GameUiModel.Screen)source.getSelectedItem();var to=(GameUiModel.Screen)target.getSelectedItem();var w=(Bridge.UiTemplate)widget.getSelectedItem();String signal=Objects.toString(event.getSelectedItem());if(signal.equals("ButtonClick"))signal+=":"+(w==null?"0":id(w.widget()));if(signal.equals("Signal"))signal=custom.getText();var condition=(Bridge.UiBinding)predicate.getSelectedItem();var entity=(Bridge.UiBinding)scope.getSelectedItem();
        if(signal.startsWith("ButtonClick:")&&(w==null||w.document()!=from.document())){status.setText("Choose a widget from the source screen");return;}
        submit("transition",id(from.id()),id(to.id()),signal,Integer.toString(action.getSelectedIndex()+1),condition==null?"":condition.encoded(),(w==null?"0":id(w.widget()))+","+(entity==null?"0":id(entity.placement())));
    }
    private final class FlowCanvas extends JComponent {
        private static final long serialVersionUID=1L;private GameUiModel.Screen dragging;private Point origin;private double dx,dy;private long flowGeneration,flowRevision;
        private GameUiModel.Screen screenAt(Point point){if(flow==null)return null;for(var screen:flow.screens().reversed())if(new Rectangle((int)screen.x(),(int)screen.y(),220,80).contains(point))return screen;return null;}
        private void cancelDrag(){dragging=null;origin=null;dx=dy=0;repaint();}
        FlowCanvas(){
            setName("ui.flow.canvas");setPreferredSize(new Dimension(1800,1000));setFocusable(true);
            var mouse=new MouseAdapter(){
                public void mousePressed(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e))return;requestFocusInWindow();cancelDrag();dragging=screenAt(e.getPoint());selectedScreen=dragging==null?0:dragging.id();buildInspector();if(dragging!=null){origin=e.getPoint();var current=latest.get();flowGeneration=current.generation();flowRevision=current.snapshot().revision();}repaint();}
                public void mouseDragged(MouseEvent e){if(dragging!=null){dx=e.getX()-origin.x;dy=e.getY()-origin.y;repaint();}}
                public void mouseReleased(MouseEvent e){if(dragging!=null&&(dx!=0||dy!=0)){double x=dragging.x()+dx,y=dragging.y()+dy;if(snap.isSelected()){x=Math.round(x/8)*8.;y=Math.round(y/8)*8.;}if(x!=dragging.x()||y!=dragging.y())commands.execute(flowGeneration,flowRevision,44,"screen-set",id(identity.id()),id(dragging.id()),"position",x+","+y).whenComplete((reply,error)->SwingUtilities.invokeLater(()->{if(error!=null)problem(error);}));}cancelDrag();}
                public void mouseClicked(MouseEvent e){if(e.getClickCount()==2&&SwingUtilities.isLeftMouseButton(e)){var screen=screenAt(e.getPoint());if(screen!=null)editScreen(screen);}}
            };addMouseListener(mouse);addMouseMotionListener(mouse);
            addKeyListener(new KeyAdapter(){public void keyPressed(KeyEvent e){if(e.getKeyCode()==KeyEvent.VK_ESCAPE){cancelDrag();e.consume();}}});
        }
        protected void paintComponent(Graphics graphics){super.paintComponent(graphics);var g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(Theme.DOCUMENT);g.fillRect(0,0,getWidth(),getHeight());if(flow!=null){for(var t:flow.transitions()){var a=flow.screens().stream().filter(s->s.id()==t.source()).findFirst().orElse(null);var b=flow.screens().stream().filter(s->s.id()==t.target()).findFirst().orElse(null);if(a!=null&&b!=null){g.setColor(Theme.ACCENT);g.drawLine((int)a.x()+220,(int)a.y()+40,(int)b.x(),(int)b.y()+40);g.setColor(Theme.SECONDARY);g.drawString(t.event(),(int)(a.x()+b.x())/2+100,(int)(a.y()+b.y())/2+30);}}for(var s:flow.screens()){int x=(int)(s.x()+(s==dragging?dx:0)),y=(int)(s.y()+(s==dragging?dy:0));g.setColor(Theme.ELEVATED);g.fillRoundRect(x,y,220,80,8,8);g.setColor(s.id()==selectedScreen?Theme.TEXT:s.id()==flow.entry()?Theme.ACCENT:Theme.BORDER);g.drawRoundRect(x,y,220,80,8,8);g.setColor(Theme.TEXT);g.drawString(s.name(),x+12,y+28);g.setColor(Theme.SECONDARY);g.drawString(s.modal()?"Modal / blocks gameplay":"Screen",x+12,y+54);}}g.dispose();}
    }
    @Override public void close(){closed=true;drafts.clear();if(canvas!=null)canvas.gameUi("","");outline.setViewportView(null);root.removeAll();palette.removeAll();inspector.removeAll();}
}
