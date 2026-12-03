package ai;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

public class Evolution extends JFrame {
    private static final long serialVersionUID = 1L;

    private static final int DEFAULT_N = 3;
    private static final double CELL_SPACING = 90.0;
    private static final int POPULATION_SIZE = 60;
    private static final int STEPS_PER_GEN = 48;
    private static final String TEXT_FILE = "evolution_text.txt";

    private final Random random = new Random();
    private int n = DEFAULT_N;
    private int generation = 0;
    private int stableReflexStreak = 0;
    private boolean milestoneReported = false;

    private List<Organism> population = new ArrayList<>();
    private Organism bestOrganism;
    private Environment demoEnvironment = new Environment();

    private Cell3DPanel leftPanel;
    private JPanel rightPanel;
    private JTextArea outputArea;
    private JPanel bottomPanel;
    private JTextField dimensionField;
    private JButton startBtn;
    private JButton pauseBtn;
    private JButton stepBtn;
    private JButton saveBtn;
    private JSlider speedSlider;

    private javax.swing.Timer evolutionTimer;
    private boolean isRunning = false;
    private boolean isPaused = false;
    private boolean suppressDimReset = false;

    public enum CellRole {
        BRAIN("脑细胞"),
        VISION("视觉细胞"),
        SWEET("甜味细胞"),
        PAIN("痛觉细胞"),
        EAT("进食细胞"),
        MOVE("运动细胞");

        public final String label;

        CellRole(String label) {
            this.label = label;
        }
    }

    public static class Cell {
        public final int ix;
        public final int iy;
        public final int iz;
        public final double x;
        public final double y;
        public final double z;
        public CellRole role;
        public double threshold;
        public double potential;
        public boolean activated;

        public Cell(int ix, int iy, int iz, double x, double y, double z, CellRole role, double threshold) {
            this.ix = ix;
            this.iy = iy;
            this.iz = iz;
            this.x = x;
            this.y = y;
            this.z = z;
            this.role = role;
            this.threshold = threshold;
        }
    }

    public static class Link {
        public final int fromX, fromY, fromZ;
        public final int toX, toY, toZ;
        public double baseWeight;
        public double weight;
        public double eligibility = 0.0;
        public boolean activeSignal;

        public Link(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, double weight) {
            this.fromX = fromX;
            this.fromY = fromY;
            this.fromZ = fromZ;
            this.toX = toX;
            this.toY = toY;
            this.toZ = toZ;
            this.baseWeight = weight;
            this.weight = weight;
        }
    }

    public static class Food {
        public final boolean toxic;
        public final int lane; // -1=左, 0=中, 1=右
        public final boolean[] pixels; // 3x3 像素图案
        public double progress = 0.0; // 0.0(出现) -> 0.5(最近) -> 1.0(远离消失)
        public double distance = 1.0;
        public boolean disappeared = false;

        public Food(boolean toxic, int lane, Random rand) {
            this.toxic = toxic;
            this.lane = lane;
            // 3x3 像素图案：无毒食物偏上行+方位列，有毒食物偏下行+方位列
            this.pixels = new boolean[9];
            int col = lane + 1; // 0=左, 1=中, 2=右
            if (!toxic) {
                pixels[0] = true;
                pixels[1] = true;
                pixels[2] = true;
                pixels[3 + col] = true; // 中行对应方位像素
            } else {
                pixels[3 + col] = true; // 中行对应方位像素
                pixels[6] = true;
                pixels[7] = true;
                pixels[8] = true;
            }
            // 轻微随机噪声：以 20% 概率翻转 1 个随机像素
            if (rand != null && rand.nextDouble() < 0.20) {
                int noiseIdx = rand.nextInt(9);
                pixels[noiseIdx] = !pixels[noiseIdx];
            }
        }

        public String laneLabel() {
            return lane < 0 ? "左" : (lane > 0 ? "右" : "中");
        }

        public String phaseLabel() {
            if (disappeared) {
                return "已消失";
            }
            if (progress <= 0.01) {
                return "出现";
            }
            if (progress < 0.45) {
                return "接近";
            }
            if (progress <= 0.55) {
                return "最近";
            }
            return "远离";
        }

        public boolean isNear() {
            return !disappeared && distance <= 0.25;
        }
    }

    public static class Environment {
        private final Random rand = new Random(777);
        private int foodIndex = 0;
        public int timeStep = 0;
        public final int maxTimeSteps = STEPS_PER_GEN;
        public Food currentFood = new Food(false, 0, rand);
        public String lastAction = "静息";
        public String lastFeedback = "无";

        public void reset() {
            foodIndex = 0;
            timeStep = 0;
            currentFood = new Food(false, 0, rand);
            lastAction = "静息";
            lastFeedback = "无";
        }

        public void advanceStep() {
            timeStep = (timeStep + 1) % maxTimeSteps;
            if (currentFood.disappeared) {
                spawnNextFood();
                return;
            }
            currentFood.progress += 0.125;
            if (currentFood.progress >= 1.0) {
                currentFood.progress = 1.0;
                currentFood.distance = 1.0;
                currentFood.disappeared = true;
                spawnNextFood();
            } else {
                currentFood.distance = Math.abs(currentFood.progress - 0.5) * 2.0;
            }
        }

        private void spawnNextFood() {
            foodIndex++;
            // 每次新生成的食物种类与前一个不同（良/毒交替并轮换左/中/右方位）
            boolean toxic = (foodIndex % 2) == 1;
            int lane = ((foodIndex / 2) % 3) - 1;
            currentFood = new Food(toxic, lane, rand);
        }
    }

    public static class Organism {
        public final int n;
        public final Cell[][][] cells;
        public final List<Link> links = new ArrayList<>();
        public final List<Cell> visionCells = new ArrayList<>();
        public Cell sweetCell;
        public Cell painCell;
        public Cell eatCell;
        public Cell moveCell;

        public double fitness = 0.0;
        public double energy = 100.0;
        public int eatGoodCount = 0;
        public int eatToxicCount = 0;
        public int avoidToxicCount = 0;
        public int goodFoodOpportunities = 0;
        public int toxicFoodOpportunities = 0;
        public int sweetAfterglowSteps = 0;
        public int painAfterglowSteps = 0;

        public Organism(int n, double spacing) {
            this.n = n;
            this.cells = new Cell[n][n][n];
            double centerOffset = (n - 1) / 2.0;
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        double cx = (ix - centerOffset) * spacing;
                        double cy = (iy - centerOffset) * spacing;
                        double cz = (iz - centerOffset) * spacing;
                        cells[ix][iy][iz] = new Cell(ix, iy, iz, cx, cy, cz, CellRole.BRAIN, 0.7);
                    }
                }
            }
        }

        public static Organism createRandom(int n, double spacing, Random rand) {
            Organism org = new Organism(n, spacing);
            List<Cell> allCells = new ArrayList<>();
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        Cell c = org.cells[ix][iy][iz];
                        c.threshold = 0.3 + rand.nextDouble() * 0.9;
                        allCells.add(c);
                    }
                }
            }
            Collections.shuffle(allCells, rand);
            int distinctVision = (n == 2) ? 4 : 9;
            for (int i = 0; i < distinctVision; i++) {
                allCells.get(i).role = CellRole.VISION;
                allCells.get(i).threshold = 0.5;
            }
            allCells.get(distinctVision).role = CellRole.SWEET;
            allCells.get(distinctVision + 1).role = CellRole.PAIN;
            allCells.get(distinctVision + 2).role = CellRole.EAT;
            allCells.get(distinctVision + 3).role = CellRole.MOVE;
            org.rebuildOrganReferences();

            int initialLinks = Math.max(12, n * n * n * 2);
            for (int i = 0; i < initialLinks; i++) {
                org.addRandomLink(rand);
            }
            return org;
        }

        public void rebuildOrganReferences() {
            visionCells.clear();
            sweetCell = null;
            painCell = null;
            eatCell = null;
            moveCell = null;
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        Cell c = cells[ix][iy][iz];
                        switch (c.role) {
                            case VISION:
                                visionCells.add(c);
                                break;
                            case SWEET:
                                sweetCell = c;
                                break;
                            case PAIN:
                                painCell = c;
                                break;
                            case EAT:
                                eatCell = c;
                                break;
                            case MOVE:
                                moveCell = c;
                                break;
                            default:
                                break;
                        }
                    }
                }
            }
            // 保证视觉点阵像素数不小于食物图像最大值（3×3 = 9 像素）
            if (!visionCells.isEmpty()) {
                int baseCount = visionCells.size();
                for (int i = baseCount; i < 9; i++) {
                    visionCells.add(visionCells.get(i % baseCount));
                }
            }
        }

        private void addRandomLink(Random rand) {
            int fx = rand.nextInt(n), fy = rand.nextInt(n), fz = rand.nextInt(n);
            int tx = rand.nextInt(n), ty = rand.nextInt(n), tz = rand.nextInt(n);
            if (fx == tx && fy == ty && fz == tz) {
                return;
            }
            double w = (rand.nextDouble() * 2.0 - 1.0) * 1.4;
            links.add(new Link(fx, fy, fz, tx, ty, tz, w));
        }

        public Organism mutateCopy(double spacing, Random rand) {
            Organism copy = new Organism(n, spacing);
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        Cell src = this.cells[ix][iy][iz];
                        Cell dst = copy.cells[ix][iy][iz];
                        dst.role = src.role;
                        dst.threshold = src.threshold;
                    }
                }
            }
            copy.rebuildOrganReferences();
            for (Link l : this.links) {
                copy.links.add(new Link(l.fromX, l.fromY, l.fromZ, l.toX, l.toY, l.toZ, l.baseWeight));
            }
            int maxLinks = n * n * n * 4;
            if (rand.nextDouble() < 0.45 && copy.links.size() < maxLinks) {
                int addCount = 1 + rand.nextInt(2);
                for (int i = 0; i < addCount && copy.links.size() < maxLinks; i++) {
                    copy.addRandomLink(rand);
                }
            }
            // 细胞随机分裂模拟：低概率以普通脑细胞为中继分裂出新的连接通路
            if (rand.nextDouble() < 0.15 && copy.links.size() + 2 <= maxLinks) {
                Cell mid = copy.cells[rand.nextInt(n)][rand.nextInt(n)][rand.nextInt(n)];
                if (mid.role == CellRole.BRAIN) {
                    int sx = rand.nextInt(n), sy = rand.nextInt(n), sz = rand.nextInt(n);
                    int tx = rand.nextInt(n), ty = rand.nextInt(n), tz = rand.nextInt(n);
                    if (!(sx == mid.ix && sy == mid.iy && sz == mid.iz)) {
                        copy.links.add(new Link(sx, sy, sz, mid.ix, mid.iy, mid.iz, (rand.nextDouble() * 2.0 - 1.0) * 1.4));
                    }
                    if (!(tx == mid.ix && ty == mid.iy && tz == mid.iz)) {
                        copy.links.add(new Link(mid.ix, mid.iy, mid.iz, tx, ty, tz, (rand.nextDouble() * 2.0 - 1.0) * 1.4));
                    }
                }
            }
            // 冗余连接修剪
            if (rand.nextDouble() < 0.30 && copy.links.size() > 4) {
                copy.links.remove(rand.nextInt(copy.links.size()));
            }
            if (!copy.links.isEmpty() && rand.nextDouble() < 0.70) {
                int count = 1 + rand.nextInt(Math.min(3, copy.links.size()));
                for (int i = 0; i < count; i++) {
                    Link l = copy.links.get(rand.nextInt(copy.links.size()));
                    l.baseWeight = Math.max(-2.5, Math.min(2.5, l.baseWeight + rand.nextGaussian() * 0.45));
                    l.weight = l.baseWeight;
                }
            }
            if (rand.nextDouble() < 0.35) {
                Cell c = copy.cells[rand.nextInt(n)][rand.nextInt(n)][rand.nextInt(n)];
                c.threshold = Math.max(0.1, Math.min(2.0, c.threshold + rand.nextGaussian() * 0.2));
            }
            return copy;
        }

        public void resetActivity() {
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        cells[ix][iy][iz].potential = 0.0;
                        cells[ix][iy][iz].activated = false;
                    }
                }
            }
            for (Link l : links) {
                l.activeSignal = false;
            }
        }

        public void step(Environment env) {
            resetActivity();
            Food food = env.currentFood;
            if (food.isNear()) {
                for (int i = 0; i < food.pixels.length && i < visionCells.size(); i++) {
                    if (food.pixels[i]) {
                        visionCells.get(i).potential = Math.max(visionCells.get(i).potential, 2.1);
                    }
                }
            }
            // 短期刺激余韵：保留近期甜味/痛觉电位参与时间关联
            if (sweetAfterglowSteps > 0 && sweetCell != null) {
                sweetCell.potential = Math.max(sweetCell.potential, 0.55 * sweetAfterglowSteps / 3.0);
                sweetAfterglowSteps--;
            }
            if (painAfterglowSteps > 0 && painCell != null) {
                painCell.potential = Math.max(painCell.potential, 0.55 * painAfterglowSteps / 3.0);
                painAfterglowSteps--;
            }

            // 通过随机连接自发传播3个微步
            for (int tick = 0; tick < 3; tick++) {
                for (int ix = 0; ix < n; ix++) {
                    for (int iy = 0; iy < n; iy++) {
                        for (int iz = 0; iz < n; iz++) {
                            Cell c = cells[ix][iy][iz];
                            c.activated = (c.potential >= c.threshold);
                        }
                    }
                }
                double[][][] nextPot = new double[n][n][n];
                for (Link l : links) {
                    Cell from = cells[l.fromX][l.fromY][l.fromZ];
                    if (from.activated) {
                        nextPot[l.toX][l.toY][l.toZ] += l.weight;
                        l.activeSignal = true;
                        l.eligibility = 1.0;
                    } else {
                        l.activeSignal = false;
                        l.eligibility *= 0.6;
                    }
                }
                for (int ix = 0; ix < n; ix++) {
                    for (int iy = 0; iy < n; iy++) {
                        for (int iz = 0; iz < n; iz++) {
                            Cell c = cells[ix][iy][iz];
                            if (c.role == CellRole.VISION && food.isNear()) {
                                c.potential = Math.max(c.potential, c.potential * 0.4 + nextPot[ix][iy][iz]);
                            } else {
                                c.potential = c.potential * 0.4 + nextPot[ix][iy][iz];
                            }
                            c.activated = (c.potential >= c.threshold);
                        }
                    }
                }
            }

            boolean doEat = eatCell != null && eatCell.activated;
            boolean doMove = moveCell != null && moveCell.activated;

            if (food.isNear()) {
                if (!food.toxic) {
                    goodFoodOpportunities++;
                } else {
                    toxicFoodOpportunities++;
                }
                boolean canReach = (food.lane == 0) || doMove;
                if (doEat && canReach) {
                    env.lastAction = food.lane == 0 ? "进食" : "侧移进食";
                    food.disappeared = true;
                    if (!food.toxic) {
                        double gain = food.lane == 0 ? 12.0 : 14.0;
                        fitness += gain;
                        energy += gain;
                        eatGoodCount++;
                        if (sweetCell != null) {
                            sweetCell.potential = 1.5;
                            sweetCell.activated = true;
                        }
                        sweetAfterglowSteps = 3;
                        env.lastFeedback = food.lane == 0 ? "甜味(+12,食物消失)" : "甜味(+14,食物消失)";
                    } else {
                        fitness -= 12.0;
                        energy = Math.max(0.0, energy - 12.0);
                        eatToxicCount++;
                        if (painCell != null) {
                            painCell.potential = 1.5;
                            painCell.activated = true;
                        }
                        painAfterglowSteps = 3;
                        env.lastFeedback = "痛觉(-12,食物消失)";
                    }
                } else if (doEat) {
                    env.lastAction = "偏位空咬";
                    fitness -= 1.0;
                    env.lastFeedback = "未对准(-1)";
                } else if (doMove) {
                    env.lastAction = "躲避";
                    if (food.toxic) {
                        fitness += 6.0;
                        avoidToxicCount++;
                        env.lastFeedback = "避毒(+6)";
                    } else {
                        fitness -= 2.0;
                        env.lastFeedback = "错过(-2)";
                    }
                } else {
                    env.lastAction = "静息";
                    if (!food.toxic) {
                        fitness -= 2.0;
                        env.lastFeedback = "饥饿(-2)";
                    } else {
                        fitness += 1.0;
                        env.lastFeedback = "安全(+1)";
                    }
                }
            } else {
                env.lastAction = doEat ? "空咬" : (doMove ? "游走" : "静息");
                if (doEat) {
                    fitness -= 0.5;
                }
                env.lastFeedback = "无接触";
            }

            // 任务A16：受甜味/痛觉余韵调制的局部突触权重微调（无反向传播）
            if (sweetAfterglowSteps > 0 || painAfterglowSteps > 0) {
                double mod = (sweetAfterglowSteps > 0 ? 0.04 : 0.0) - (painAfterglowSteps > 0 ? 0.05 : 0.0);
                for (Link l : links) {
                    if (l.eligibility > 0.2) {
                        double delta = Math.signum(l.weight == 0 ? 1.0 : l.weight) * mod * l.eligibility;
                        l.weight = Math.max(-2.5, Math.min(2.5, l.weight + delta));
                    }
                }
            }
        }

        public void evaluate(int steps) {
            fitness = 0.0;
            energy = 100.0;
            eatGoodCount = 0;
            eatToxicCount = 0;
            avoidToxicCount = 0;
            goodFoodOpportunities = 0;
            toxicFoodOpportunities = 0;
            sweetAfterglowSteps = 0;
            painAfterglowSteps = 0;
            for (Link l : links) {
                l.weight = l.baseWeight;
                l.eligibility = 0.0;
            }
            Environment env = new Environment();
            for (int s = 0; s < steps; s++) {
                step(env);
                env.advanceStep();
            }
        }
    }

    public Evolution() {
        this.setTitle("Evolution - 细胞群随机演化仿真");
        this.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        GraphicsConfiguration gc = this.getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        this.setBounds(
                bounds.x + insets.left,
                bounds.y + insets.top,
                bounds.width - insets.left - insets.right,
                bounds.height - insets.top - insets.bottom
        );

        leftPanel = new Cell3DPanel();
        leftPanel.setBackground(new Color(20, 24, 35));
        this.getContentPane().add(leftPanel, BorderLayout.CENTER);

        rightPanel = new JPanel(new BorderLayout());
        rightPanel.setBackground(new Color(25, 25, 30));
        rightPanel.setPreferredSize(new Dimension(560, 0));
        rightPanel.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Color.DARK_GRAY));

        outputArea = new JTextArea();
        outputArea.setBackground(new Color(25, 25, 30));
        outputArea.setForeground(new Color(220, 225, 235));
        outputArea.setFont(new Font("微软雅黑", Font.PLAIN, 13));
        outputArea.setEditable(false);
        outputArea.setLineWrap(true);
        outputArea.setWrapStyleWord(true);
        outputArea.setMargin(new Insets(12, 12, 12, 12));
        JScrollPane scrollPane = new JScrollPane(outputArea);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        rightPanel.add(scrollPane, BorderLayout.CENTER);
        this.getContentPane().add(rightPanel, BorderLayout.EAST);

        initBottomPanel();
        loadOrInitPopulation();

        this.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                saveCurrentState(false);
            }
        });
    }

    private void initBottomPanel() {
        bottomPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 22));
        bottomPanel.setBackground(new Color(30, 35, 45));
        bottomPanel.setPreferredSize(new Dimension(0, 80));
        bottomPanel.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Color.DARK_GRAY));

        JLabel dimLabel = new JLabel("维边长 (2-9):");
        dimLabel.setForeground(Color.WHITE);
        dimLabel.setFont(new Font("微软雅黑", Font.PLAIN, 13));
        dimensionField = createDimensionField();

        startBtn = new JButton("开始演化");
        pauseBtn = new JButton("暂停");
        pauseBtn.setEnabled(false);
        stepBtn = new JButton("单步演示");
        saveBtn = new JButton("保存状态");

        JLabel speedLabel = new JLabel("速度:");
        speedLabel.setForeground(Color.WHITE);
        speedLabel.setFont(new Font("微软雅黑", Font.PLAIN, 13));
        speedSlider = new JSlider(1, 100, 70);
        speedSlider.setBackground(new Color(30, 35, 45));
        speedSlider.setPreferredSize(new Dimension(130, 22));

        startBtn.addActionListener(e -> startEvolution());
        pauseBtn.addActionListener(e -> togglePause());
        stepBtn.addActionListener(e -> stepDemo());
        saveBtn.addActionListener(e -> saveCurrentState(true));
        speedSlider.addChangeListener(e -> {
            if (evolutionTimer != null) {
                evolutionTimer.setDelay(calcTimerDelay());
            }
        });

        bottomPanel.add(dimLabel);
        bottomPanel.add(dimensionField);
        bottomPanel.add(startBtn);
        bottomPanel.add(pauseBtn);
        bottomPanel.add(stepBtn);
        bottomPanel.add(saveBtn);
        bottomPanel.add(speedLabel);
        bottomPanel.add(speedSlider);
        this.getContentPane().add(bottomPanel, BorderLayout.SOUTH);
    }

    private int calcTimerDelay() {
        int val = speedSlider.getValue();
        if (val <= 35) {
            return 850 - val * 15; // 慢速区：835ms ~ 325ms，清晰展示单步时间推进与细胞/连接激活态
        }
        return Math.max(10, 300 - (val - 35) * 4);
    }

    public Cell3DPanel getLeftPanel() { return leftPanel; }
    public JPanel getRightPanel() { return rightPanel; }
    public JTextArea getOutputArea() { return outputArea; }
    public JPanel getBottomPanel() { return bottomPanel; }
    public JTextField getDimensionField() { return dimensionField; }
    public JButton getStartBtn() { return startBtn; }
    public JButton getPauseBtn() { return pauseBtn; }
    public JButton getStepBtn() { return stepBtn; }
    public JButton getSaveBtn() { return saveBtn; }
    public JSlider getSpeedSlider() { return speedSlider; }
    public Organism getBestOrganism() { return bestOrganism; }
    public int getGeneration() { return generation; }
    public int getDimension() { return n; }
    public Environment getDemoEnvironment() { return demoEnvironment; }
    public int getTimerDelayForTest() { return calcTimerDelay(); }
    public void tickForTest() { onEvolutionTick(); }
    public void runOneGenerationForTest(boolean advanceDemo) { runOneGeneration(advanceDemo); }
    public void stepDemoForTest() { stepDemo(); }

    private JTextField createDimensionField() {
        JTextField field = new JTextField(String.valueOf(n), 3);
        field.setHorizontalAlignment(JTextField.CENTER);
        field.setFont(new Font("微软雅黑", Font.BOLD, 14));

        ((AbstractDocument) field.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr)
                    throws BadLocationException {
                replace(fb, offset, 0, string, attr);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs)
                    throws BadLocationException {
                if (text == null || !text.matches("[2-9]")) {
                    return;
                }
                int docLen = fb.getDocument().getLength();
                if (docLen > 0 && length == 0) {
                    super.replace(fb, 0, docLen, text, attrs);
                    return;
                }
                super.replace(fb, offset, length, text, attrs);
            }

            @Override
            public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
                if (fb.getDocument().getLength() - length <= 0) {
                    return;
                }
                super.remove(fb, offset, length);
            }
        });

        field.getDocument().addDocumentListener(new DocumentListener() {
            private void onTextChanged() {
                if (suppressDimReset) {
                    return;
                }
                String text = field.getText();
                if (text != null && text.matches("[2-9]")) {
                    resetCellDimension(Integer.parseInt(text));
                }
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                onTextChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onTextChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onTextChanged();
            }
        });

        return field;
    }

    private void loadOrInitPopulation() {
        File dataFile = new File(EvolutionData.DEFAULT_FILE);
        try {
            EvolutionData loaded = EvolutionData.load(dataFile);
            if (loaded != null) {
                this.n = loaded.dimension;
                this.generation = loaded.generation;
                suppressDimReset = true;
                dimensionField.setText(String.valueOf(this.n));
                suppressDimReset = false;

                Organism restored = new Organism(this.n, CELL_SPACING);
                for (EvolutionData.CellRecord rec : loaded.cellRecords) {
                    if (rec.ix >= 0 && rec.ix < n && rec.iy >= 0 && rec.iy < n && rec.iz >= 0 && rec.iz < n) {
                        Cell c = restored.cells[rec.ix][rec.iy][rec.iz];
                        c.role = CellRole.valueOf(rec.roleName);
                        c.threshold = rec.threshold;
                    }
                }
                restored.rebuildOrganReferences();
                for (EvolutionData.LinkRecord lr : loaded.linkRecords) {
                    restored.links.add(new Link(lr.fromX, lr.fromY, lr.fromZ, lr.toX, lr.toY, lr.toZ, lr.weight));
                }
                restored.fitness = loaded.bestFitness;
                bestOrganism = restored;

                population.clear();
                population.add(restored);
                while (population.size() < POPULATION_SIZE) {
                    population.add(restored.mutateCopy(CELL_SPACING, random));
                }
                demoEnvironment.reset();
                leftPanel.updateView(bestOrganism, demoEnvironment, generation);
                appendOutput(String.format("已从 %s 恢复演化状态：第 %d 代，维边长 n = %d，最高适应度 = %.1f。",
                        EvolutionData.DEFAULT_FILE, generation, n, bestOrganism.fitness));
                return;
            }
        } catch (Exception ex) {
            appendOutput("读取历史演化数据失败，将重新初始化：" + ex.getMessage());
        }
        initFreshPopulation();
    }

    private void initFreshPopulation() {
        generation = 0;
        population.clear();
        for (int i = 0; i < POPULATION_SIZE; i++) {
            population.add(Organism.createRandom(n, CELL_SPACING, random));
        }
        bestOrganism = population.get(0);
        demoEnvironment.reset();
        leftPanel.updateView(bestOrganism, demoEnvironment, generation);
        appendOutput(String.format("系统初始化完成：维边长 n = %d，细胞群总数 = %d（%d×%d×%d），种群数量 = %d。",
                n, n * n * n, n, n, n, POPULATION_SIZE));
    }

    private void resetCellDimension(int newN) {
        if (newN < 2 || newN > 9) {
            return;
        }
        stopEvolution();
        this.n = newN;
        initFreshPopulation();
        appendOutput(String.format("已重置细胞维边长 n = %d。", n));
    }

    private void startEvolution() {
        if (evolutionTimer != null) {
            evolutionTimer.stop();
        }
        isRunning = true;
        isPaused = false;
        startBtn.setEnabled(false);
        pauseBtn.setEnabled(true);
        pauseBtn.setText("暂停");

        evolutionTimer = new javax.swing.Timer(calcTimerDelay(), e -> onEvolutionTick());
        evolutionTimer.start();
        appendOutput("开始连续随机演化...");
    }

    private void onEvolutionTick() {
        if (speedSlider.getValue() <= 35 && bestOrganism != null) {
            // 极慢/慢速模式：以时间为步长逐帧推进，展示食物移动与细胞/连接激活态
            demoEnvironment.advanceStep();
            if (demoEnvironment.timeStep == 0) {
                runOneGeneration(false);
            }
            bestOrganism.step(demoEnvironment);
            leftPanel.updateView(bestOrganism, demoEnvironment, generation);
        } else {
            runOneGeneration(true);
        }
    }

    private void stopEvolution() {
        if (evolutionTimer != null) {
            evolutionTimer.stop();
        }
        isRunning = false;
        isPaused = false;
        if (startBtn != null) {
            startBtn.setEnabled(true);
        }
        if (pauseBtn != null) {
            pauseBtn.setEnabled(false);
            pauseBtn.setText("暂停");
        }
    }

    private void togglePause() {
        if (!isRunning || evolutionTimer == null) {
            return;
        }
        if (isPaused) {
            isPaused = false;
            pauseBtn.setText("暂停");
            evolutionTimer.start();
            appendOutput("继续演化...");
        } else {
            isPaused = true;
            pauseBtn.setText("继续");
            evolutionTimer.stop();
            appendOutput("已暂停，可旋转/缩放观察或点击单步演示。");
        }
    }

    private void runOneGeneration(boolean advanceDemo) {
        generation++;
        double totalFitness = 0.0;
        for (Organism org : population) {
            org.evaluate(STEPS_PER_GEN);
            totalFitness += org.fitness;
        }
        double avgFitness = totalFitness / population.size();
        population.sort(Comparator.comparingDouble((Organism o) -> o.fitness).reversed());
        bestOrganism = population.get(0);

        int eliteCount = Math.max(2, POPULATION_SIZE / 5);
        int immigrantCount = Math.max(2, POPULATION_SIZE / 10);
        List<Organism> nextGen = new ArrayList<>(POPULATION_SIZE);
        for (int i = 0; i < eliteCount; i++) {
            nextGen.add(population.get(i));
        }
        while (nextGen.size() < POPULATION_SIZE - immigrantCount) {
            Organism parent = population.get(random.nextInt(eliteCount));
            nextGen.add(parent.mutateCopy(CELL_SPACING, random));
        }
        while (nextGen.size() < POPULATION_SIZE) {
            nextGen.add(Organism.createRandom(n, CELL_SPACING, random));
        }
        population = nextGen;

        if (advanceDemo) {
            demoEnvironment.advanceStep();
            bestOrganism.step(demoEnvironment);
            leftPanel.updateView(bestOrganism, demoEnvironment, generation);
        }

        double goodEatRate = bestOrganism.goodFoodOpportunities > 0
                ? bestOrganism.eatGoodCount * 100.0 / bestOrganism.goodFoodOpportunities : 0.0;
        double toxicAvoidRate = bestOrganism.toxicFoodOpportunities > 0
                ? (bestOrganism.toxicFoodOpportunities - bestOrganism.eatToxicCount) * 100.0 / bestOrganism.toxicFoodOpportunities : 0.0;

        appendOutput(String.format("第 %d 代 | 最优:%.1f 平均:%.1f | 良食进食率:%.0f%% 毒物避开率:%.0f%% | 连接:%d",
                generation, bestOrganism.fitness, avgFitness, goodEatRate, toxicAvoidRate, bestOrganism.links.size()));

        if (goodEatRate >= 80.0 && toxicAvoidRate >= 80.0) {
            stableReflexStreak++;
            if (stableReflexStreak >= 5 && !milestoneReported) {
                milestoneReported = true;
                appendOutput(String.format("★ 里程碑：第 %d 代已连续 %d 代稳定区分无毒与有毒食物，形成条件反射！",
                        generation, stableReflexStreak));
            }
        } else {
            stableReflexStreak = 0;
            milestoneReported = false;
        }

        if (generation % 20 == 0) {
            saveCurrentState(false);
        }
    }

    private void stepDemo() {
        if (isRunning && !isPaused) {
            togglePause();
        }
        if (bestOrganism == null) {
            return;
        }
        demoEnvironment.advanceStep();
        bestOrganism.step(demoEnvironment);
        leftPanel.updateView(bestOrganism, demoEnvironment, generation);

        String foodDesc = (demoEnvironment.currentFood.toxic ? "有毒食物" : "无毒食物")
                + "[" + demoEnvironment.currentFood.laneLabel() + "|" + demoEnvironment.currentFood.phaseLabel() + "]";
        appendOutput(String.format("[单步演示 t=%d/%d] 食物:%s (距离=%.2f) | 动作:%s | 反馈:%s | 能量:%.1f",
                demoEnvironment.timeStep + 1, demoEnvironment.maxTimeSteps,
                foodDesc, demoEnvironment.currentFood.distance,
                demoEnvironment.lastAction, demoEnvironment.lastFeedback, bestOrganism.energy));
    }

    private void saveCurrentState(boolean logMessage) {
        if (bestOrganism == null) {
            return;
        }
        EvolutionData data = new EvolutionData();
        data.generation = generation;
        data.dimension = n;
        data.bestFitness = bestOrganism.fitness;
        for (int ix = 0; ix < n; ix++) {
            for (int iy = 0; iy < n; iy++) {
                for (int iz = 0; iz < n; iz++) {
                    Cell c = bestOrganism.cells[ix][iy][iz];
                    data.cellRecords.add(new EvolutionData.CellRecord(ix, iy, iz, c.role.name(), c.threshold));
                }
            }
        }
        for (Link l : bestOrganism.links) {
            data.linkRecords.add(new EvolutionData.LinkRecord(
                    l.fromX, l.fromY, l.fromZ, l.toX, l.toY, l.toZ, l.baseWeight));
        }
        try {
            EvolutionData.save(new File(EvolutionData.DEFAULT_FILE), data);
            if (outputArea != null) {
                Files.write(Paths.get(TEXT_FILE), outputArea.getText().getBytes(StandardCharsets.UTF_8));
            }
            if (logMessage) {
                appendOutput("已保存当前第 " + generation + " 代最优个体至 " + EvolutionData.DEFAULT_FILE
                        + "，文本日志已保存至 " + TEXT_FILE);
            }
        } catch (IOException ex) {
            appendOutput("保存失败：" + ex.getMessage());
        }
    }

    private void appendOutput(String text) {
        if (outputArea == null) {
            return;
        }
        outputArea.append(text + "\n");
        if (outputArea.getLineCount() > 250) {
            try {
                int endOffset = outputArea.getLineEndOffset(50);
                outputArea.replaceRange("", 0, endOffset);
            } catch (BadLocationException ignored) {
            }
        }
        outputArea.setCaretPosition(outputArea.getDocument().getLength());
    }

    private static class ProjectedCell {
        final Cell cell;
        final double screenX;
        final double screenY;
        final double depth;
        final double radius;

        ProjectedCell(Cell cell, double screenX, double screenY, double depth, double radius) {
            this.cell = cell;
            this.screenX = screenX;
            this.screenY = screenY;
            this.depth = depth;
            this.radius = radius;
        }
    }

    public static class Cell3DPanel extends JPanel {
        private static final long serialVersionUID = 1L;

        private Organism organism;
        private Environment environment;
        private int generation;
        private double yaw = Math.toRadians(35);
        private double pitch = Math.toRadians(22);
        private double zoom = 0.9;

        private int lastMouseX;
        private int lastMouseY;
        private boolean draggingLeft = false;

        private static final double BASE_RADIUS = 16.0;

        Cell3DPanel() {
            MouseAdapter mouseHandler = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        draggingLeft = true;
                        lastMouseX = e.getX();
                        lastMouseY = e.getY();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        draggingLeft = false;
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (!draggingLeft) {
                        return;
                    }
                    int dx = e.getX() - lastMouseX;
                    int dy = e.getY() - lastMouseY;
                    lastMouseX = e.getX();
                    lastMouseY = e.getY();

                    yaw += dx * 0.01;
                    pitch += dy * 0.01;
                    repaint();
                }
            };
            this.addMouseListener(mouseHandler);
            this.addMouseMotionListener(mouseHandler);

            this.addMouseWheelListener((MouseWheelEvent e) -> {
                int rotation = e.getWheelRotation();
                if (rotation < 0) {
                    zoom *= Math.pow(1.1, -rotation);
                } else if (rotation > 0) {
                    zoom /= Math.pow(1.1, rotation);
                }
                zoom = Math.max(0.2, Math.min(5.0, zoom));
                repaint();
            });
        }

        public void updateView(Organism organism, Environment environment, int generation) {
            this.organism = organism;
            this.environment = environment;
            this.generation = generation;
            repaint();
        }

        public double getYaw() { return yaw; }
        public double getPitch() { return pitch; }
        public double getZoom() { return zoom; }

        public Point2D.Double project3D(double x, double y, double z,
                                         double centerX, double centerY,
                                         double cosY, double sinY, double cosP, double sinP) {
            double x1 = x * cosY + z * sinY;
            double z1 = -x * sinY + z * cosY;
            double y2 = y * cosP - z1 * sinP;
            return new Point2D.Double(centerX + x1 * zoom, centerY + y2 * zoom);
        }

        private double projectDepth(double x, double y, double z,
                                    double cosY, double sinY, double cosP, double sinP) {
            double z1 = -x * sinY + z * cosY;
            return y * sinP + z1 * cosP;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (organism == null) {
                return;
            }

            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            double centerX = getWidth() / 2.0;
            double centerY = getHeight() / 2.0 - 20.0;
            double cosY = Math.cos(yaw);
            double sinY = Math.sin(yaw);
            double cosP = Math.cos(pitch);
            double sinP = Math.sin(pitch);

            drawEnvironmentAndOrgans(g2, centerX, centerY, cosY, sinY, cosP, sinP);
            drawLinks(g2, centerX, centerY, cosY, sinY, cosP, sinP);
            drawCells(g2, centerX, centerY, cosY, sinY, cosP, sinP);
            drawOverlayLegend(g2);
        }

        private void drawEnvironmentAndOrgans(Graphics2D g2, double centerX, double centerY,
                                              double cosY, double sinY, double cosP, double sinP) {
            double halfExtent = ((organism.n - 1) / 2.0 + 0.8) * CELL_SPACING;
            double organY = ((organism.n - 1) / 2.0 + 1.0) * CELL_SPACING;
            double planeY = ((organism.n - 1) / 2.0 + 1.65) * CELL_SPACING;

            // 1. 环境平面（位于细胞群与器官下方）
            Point2D.Double p1 = project3D(-halfExtent, planeY, -halfExtent, centerX, centerY, cosY, sinY, cosP, sinP);
            Point2D.Double p2 = project3D(halfExtent, planeY, -halfExtent, centerX, centerY, cosY, sinY, cosP, sinP);
            Point2D.Double p3 = project3D(halfExtent, planeY, halfExtent, centerX, centerY, cosY, sinY, cosP, sinP);
            Point2D.Double p4 = project3D(-halfExtent, planeY, halfExtent, centerX, centerY, cosY, sinY, cosP, sinP);

            Path2D.Double plane = new Path2D.Double();
            plane.moveTo(p1.x, p1.y);
            plane.lineTo(p2.x, p2.y);
            plane.lineTo(p3.x, p3.y);
            plane.lineTo(p4.x, p4.y);
            plane.closePath();
            g2.setColor(new Color(32, 46, 62, 160));
            g2.fill(plane);
            g2.setStroke(new BasicStroke(1.2f));
            g2.setColor(new Color(75, 110, 140, 200));
            g2.draw(plane);

            // 2. 在环境平面上绘制走直线出现、接近、远离、消失的 3x3 食物像素图案（含左/中/右方位）
            if (environment != null && environment.currentFood != null && !environment.currentFood.disappeared) {
                Food food = environment.currentFood;
                double foodX = food.lane * halfExtent * 0.55;
                double foodZ = -halfExtent * 0.85 + food.progress * halfExtent * 1.7;
                Point2D.Double fp = project3D(foodX, planeY, foodZ, centerX, centerY, cosY, sinY, cosP, sinP);
                double pixSize = 7.0 * zoom;
                Color foodColor = food.toxic ? new Color(231, 76, 60) : new Color(46, 204, 113);
                for (int i = 0; i < food.pixels.length; i++) {
                    int col = i % 3;
                    int row = i / 3;
                    double ox = (col - 1.5) * pixSize;
                    double oy = (row - 1.5) * pixSize;
                    g2.setColor(food.pixels[i] ? foodColor : new Color(60, 70, 85));
                    g2.fillRect((int) (fp.x + ox), (int) (fp.y + oy), (int) Math.max(2, pixSize - 1), (int) Math.max(2, pixSize - 1));
                }
                g2.setFont(new Font("微软雅黑", Font.PLAIN, 11));
                g2.setColor(foodColor);
                g2.drawString((food.toxic ? "有毒" : "无毒") + "(" + food.laneLabel() + "|" + food.phaseLabel() + ")",
                        (int) (fp.x + pixSize * 1.8 + 4), (int) fp.y);
            }

            // 3. 在细胞群下方用像素点阵绘制输入/输出器官，每个像素与对应脑细胞相连（视觉点阵排列不小于食物 3×3 最大值）
            double organOffset = halfExtent * 0.65;
            int visCols = 3;
            drawOrganMatrix(g2, "视觉点阵", -organOffset, organY, -organOffset * 0.4,
                    visCols, new Color(0, 220, 255), organism.visionCells,
                    centerX, centerY, cosY, sinY, cosP, sinP);
            drawOrganMatrix(g2, "甜/痛点阵", 0, organY, organOffset * 0.45,
                    2, new Color(46, 230, 120),
                    listOfNonNull(organism.sweetCell, organism.painCell),
                    centerX, centerY, cosY, sinY, cosP, sinP);
            drawOrganMatrix(g2, "进食点阵", organOffset * 0.7, organY, -organOffset * 0.4,
                    1, new Color(255, 215, 40),
                    listOfNonNull(organism.eatCell),
                    centerX, centerY, cosY, sinY, cosP, sinP);
            drawOrganMatrix(g2, "运动点阵", organOffset * 0.7, organY, organOffset * 0.45,
                    1, new Color(195, 110, 255),
                    listOfNonNull(organism.moveCell),
                    centerX, centerY, cosY, sinY, cosP, sinP);
        }

        private List<Cell> listOfNonNull(Cell... items) {
            List<Cell> list = new ArrayList<>();
            for (Cell c : items) {
                if (c != null) {
                    list.add(c);
                }
            }
            return list;
        }

        private void drawOrganMatrix(Graphics2D g2, String name, double ox, double oy, double oz,
                                     int cols, Color activeColor, List<Cell> targets,
                                     double centerX, double centerY,
                                     double cosY, double sinY, double cosP, double sinP) {
            if (targets.isEmpty()) {
                return;
            }
            double step3D = 18.0;
            int rows = (int) Math.ceil(targets.size() / (double) cols);
            double pixSize = Math.max(5.0, 9.0 * zoom);

            for (int i = 0; i < targets.size(); i++) {
                Cell target = targets.get(i);
                int col = i % cols;
                int row = i / cols;
                double px = ox + (col - (cols - 1) / 2.0) * step3D;
                double pz = oz + (row - (rows - 1) / 2.0) * step3D;
                Point2D.Double pp = project3D(px, oy, pz, centerX, centerY, cosY, sinY, cosP, sinP);
                Point2D.Double tp = project3D(target.x, target.y, target.z, centerX, centerY, cosY, sinY, cosP, sinP);

                boolean active = target.activated;
                Color c = activeColor;
                if (target.role == CellRole.PAIN) {
                    c = new Color(255, 80, 80);
                }

                g2.setStroke(new BasicStroke(active ? 1.5f : 0.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                        1.0f, new float[]{4f, 4f}, 0f));
                g2.setColor(active ? c : new Color(c.getRed(), c.getGreen(), c.getBlue(), 70));
                g2.draw(new Line2D.Double(pp.x, pp.y, tp.x, tp.y));

                g2.setColor(active ? c : new Color(45, 55, 70));
                g2.fillRect((int) (pp.x - pixSize / 2), (int) (pp.y - pixSize / 2), (int) pixSize, (int) pixSize);
                g2.setStroke(new BasicStroke(1.0f));
                g2.setColor(active ? Color.WHITE : Color.GRAY);
                g2.drawRect((int) (pp.x - pixSize / 2), (int) (pp.y - pixSize / 2), (int) pixSize, (int) pixSize);
            }

            Point2D.Double labelPt = project3D(ox, oy, oz + rows * step3D * 0.5, centerX, centerY, cosY, sinY, cosP, sinP);
            g2.setFont(new Font("微软雅黑", Font.PLAIN, 11));
            g2.setColor(Color.WHITE);
            g2.drawString(name, (int) (labelPt.x - 22), (int) (labelPt.y + 14));
        }

        private void drawLinks(Graphics2D g2, double centerX, double centerY,
                               double cosY, double sinY, double cosP, double sinP) {
            for (Link l : organism.links) {
                Cell from = organism.cells[l.fromX][l.fromY][l.fromZ];
                Cell to = organism.cells[l.toX][l.toY][l.toZ];
                Point2D.Double p1 = project3D(from.x, from.y, from.z, centerX, centerY, cosY, sinY, cosP, sinP);
                Point2D.Double p2 = project3D(to.x, to.y, to.z, centerX, centerY, cosY, sinY, cosP, sinP);
                float stroke = (float) Math.max(0.8, Math.min(3.5, Math.abs(l.weight) * 1.6));
                g2.setStroke(new BasicStroke(stroke));
                if (l.activeSignal) {
                    g2.setColor(l.weight >= 0 ? new Color(255, 220, 60, 220) : new Color(255, 100, 120, 220));
                } else {
                    g2.setColor(new Color(110, 130, 155, 70));
                }
                g2.draw(new Line2D.Double(p1.x, p1.y, p2.x, p2.y));
            }
        }

        private void drawCells(Graphics2D g2, double centerX, double centerY,
                               double cosY, double sinY, double cosP, double sinP) {
            List<ProjectedCell> projected = new ArrayList<>();
            for (Cell[][] plane : organism.cells) {
                for (Cell[] row : plane) {
                    for (Cell cell : row) {
                        Point2D.Double pt = project3D(cell.x, cell.y, cell.z, centerX, centerY, cosY, sinY, cosP, sinP);
                        double depth = projectDepth(cell.x, cell.y, cell.z, cosY, sinY, cosP, sinP);
                        double r = (cell.activated ? BASE_RADIUS * 1.15 : BASE_RADIUS) * zoom;
                        projected.add(new ProjectedCell(cell, pt.x, pt.y, depth, r));
                    }
                }
            }
            projected.sort(Comparator.comparingDouble((ProjectedCell p) -> p.depth).reversed());
            for (ProjectedCell pc : projected) {
                drawSphere(g2, pc);
            }
        }

        private void drawSphere(Graphics2D g2, ProjectedCell pc) {
            if (pc.radius < 1.0) {
                return;
            }
            Color mid;
            switch (pc.cell.role) {
                case VISION:
                    mid = pc.cell.activated ? new Color(0, 230, 255) : new Color(41, 128, 185);
                    break;
                case SWEET:
                    mid = pc.cell.activated ? new Color(46, 240, 130) : new Color(39, 174, 96);
                    break;
                case PAIN:
                    mid = pc.cell.activated ? new Color(255, 80, 80) : new Color(192, 57, 43);
                    break;
                case EAT:
                    mid = pc.cell.activated ? new Color(255, 225, 60) : new Color(212, 172, 13);
                    break;
                case MOVE:
                    mid = pc.cell.activated ? new Color(210, 120, 255) : new Color(142, 68, 173);
                    break;
                default:
                    mid = pc.cell.activated ? new Color(100, 190, 255) : new Color(68, 92, 118);
                    break;
            }
            Color highlight = mid.brighter();
            Color shadow = mid.darker().darker();

            float r = (float) pc.radius;
            float x = (float) (pc.screenX - r);
            float y = (float) (pc.screenY - r);
            float focusX = (float) (pc.screenX - r * 0.35f);
            float focusY = (float) (pc.screenY - r * 0.35f);

            RadialGradientPaint paint = new RadialGradientPaint(
                    new Point2D.Float((float) pc.screenX, (float) pc.screenY),
                    r,
                    new Point2D.Float(focusX, focusY),
                    new float[]{0.0f, 0.55f, 1.0f},
                    new Color[]{highlight, mid, shadow},
                    MultipleGradientPaint.CycleMethod.NO_CYCLE
            );
            g2.setPaint(paint);
            g2.fill(new Ellipse2D.Float(x, y, r * 2.0f, r * 2.0f));
            if (pc.cell.activated) {
                g2.setStroke(new BasicStroke(1.8f));
                g2.setColor(new Color(255, 255, 255, 210));
                g2.draw(new Ellipse2D.Float(x, y, r * 2.0f, r * 2.0f));
            }
        }

        private void drawOverlayLegend(Graphics2D g2) {
            g2.setFont(new Font("微软雅黑", Font.BOLD, 13));
            g2.setColor(Color.WHITE);
            int stepNow = environment != null ? environment.timeStep + 1 : 0;
            int stepMax = environment != null ? environment.maxTimeSteps : STEPS_PER_GEN;
            g2.drawString(String.format("代数: %d  |  时间步: %d/%d  |  最优适应度: %.1f  |  能量: %.1f  |  轴测投影",
                    generation, stepNow, stepMax, organism.fitness, organism.energy), 16, 24);

            g2.setFont(new Font("微软雅黑", Font.PLAIN, 11));
            g2.setColor(new Color(180, 200, 220));
            g2.drawString("图例: 蓝=视觉  绿=甜味  红=痛觉  黄=进食  紫=运动  灰蓝=脑细胞  (滚轮缩放 / 左键拖拽旋转)", 16, 44);
        }
    }

    public static class main {
        public static void main(String[] args) {
            SwingUtilities.invokeLater(() -> {
                Evolution window = new Evolution();
                window.setVisible(true);
            });
        }
    }
}
