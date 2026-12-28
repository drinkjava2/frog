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
    private static final int STEPS_PER_GEN = 96;
    private static final String TEXT_FILE = "evolution_text.sav";

    private final Random random = new Random();
    private int n = DEFAULT_N;
    private int generation = 0;
    private int stableReflexStreak = 0;
    private boolean milestoneReported = false;

    private List<Organism> population = new ArrayList<>();
    private Organism bestOrganism;
    private Environment demoEnvironment = new Environment();

    private FitnessBarPanel fitnessBarPanel;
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
    private JSlider organismSlider;
    private int selectedOrganismIndex = 1;
    private int currentEvalIndex = 0;
    private long currentRoundSeed = System.nanoTime();
    private List<FitnessBarEntry> lastCompletedRoundEntries = new ArrayList<>();
    private List<Organism> lastCompletedPopulation = new ArrayList<>();

    private javax.swing.Timer evolutionTimer;
    private boolean isRunning = false;
    private boolean isPaused = false;
    private Environment selectedStepEnv = null;
    private boolean suppressDimReset = false;
    private long lastTurboRefreshMs = 0L;
    private double lastRoundMs = 0.0;

    public enum CellRole {
        BRAIN("脑细胞"),
        VISION("视觉细胞"),
        SWEET("甜味细胞"),
        PAIN("苦味细胞"),
        EAT("咬下细胞"),
        MOVE("松口细胞"),
        MOVE_RIGHT("右移细胞");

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

        public double distance() {
            double dx = toX - fromX;
            double dy = toY - fromY;
            double dz = toZ - fromZ;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        public double attenuation() {
            return 1.0 / (1.0 + 0.1 * distance());
        }

        public int delayTicks() {
            return Math.min(1, (int) Math.floor(distance() / 2.0));
        }
    }

    public static class Food {
        public final boolean toxic;
        public final int lane; // -1=左, 0=中, 1=右
        public final int patternVariant; // 0 或 1，用于同一毒性的多种像素图案
        public final boolean[] pixels; // 3x3 像素图案
        public double progress = 0.0; // 0.0(出现) -> 0.5(最近) -> 1.0(远离消失)
        public double distance = 1.0;
        public boolean disappeared = false;

        public Food(boolean toxic, int lane, Random rand) {
            this(toxic, lane, rand != null ? rand.nextInt(2) : 0, rand);
        }

        public Food(boolean toxic, int lane, int patternVariant, Random rand) {
            this.toxic = toxic;
            this.lane = lane;
            this.patternVariant = Math.floorMod(patternVariant, 2);
            // 3x3 像素图案：无毒与有毒各有 2 种基础图案，并保留中行方位像素
            this.pixels = new boolean[9];
            int col = lane + 1; // 0=左, 1=中, 2=右
            if (!toxic) {
                if (this.patternVariant == 0) {
                    pixels[0] = true;
                    pixels[1] = true;
                    pixels[2] = true;
                } else {
                    pixels[0] = true;
                    pixels[2] = true;
                    pixels[4] = true;
                }
                pixels[3 + col] = true; // 中行对应方位像素
            } else {
                pixels[3 + col] = true; // 中行对应方位像素
                if (this.patternVariant == 0) {
                    pixels[6] = true;
                    pixels[7] = true;
                    pixels[8] = true;
                } else {
                    pixels[4] = true;
                    pixels[6] = true;
                    pixels[8] = true;
                }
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
        private final Random rand = new Random();
        private int foodIndex = 0;
        public int timeStep = 0;
        public final int maxTimeSteps = STEPS_PER_GEN;
        public Food currentFood = new Food(false, 0, rand);
        public String lastAction = "静息";
        public String lastFeedback = "无";

        public void reset() {
            reset(System.nanoTime());
        }

        public void reset(long seed) {
            rand.setSeed(seed);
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
            // 每次新生成的食物种类与前一个不同（良/毒交替、仅从中路直线移动与多种像素图案）
            boolean toxic = (foodIndex % 2) == 1;
            int lane = 0;
            int patternVariant = (foodIndex / 2) % 2;
            currentFood = new Food(toxic, lane, patternVariant, rand);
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
        public Cell moveRightCell;

        public double fitness = 0.0;
        public double eatGoodFitness = 0.0;
        public double avoidToxicFitness = 0.0;
        public double penaltyFitness = 0.0;
        public boolean evaluatedInRound = false;
        public int lineageId = -1;
        public Environment lastEnv = new Environment();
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
            int distinctVision = (n == 2) ? 3 : 9;
            for (int i = 0; i < distinctVision; i++) {
                allCells.get(i).role = CellRole.VISION;
                allCells.get(i).threshold = 0.5;
            }
            allCells.get(distinctVision).role = CellRole.SWEET;
            allCells.get(distinctVision + 1).role = CellRole.PAIN;
            allCells.get(distinctVision + 2).role = CellRole.EAT;
            allCells.get(distinctVision + 3).role = CellRole.MOVE;
            allCells.get(distinctVision + 4).role = CellRole.MOVE_RIGHT;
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
            moveRightCell = null;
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
                            case MOVE_RIGHT:
                                moveRightCell = c;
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
            return mutateCopy(spacing, rand, rand.nextDouble() < 0.15);
        }

        public Organism mutateCopy(double spacing, Random rand, boolean largeMutation) {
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

        public int[] stepOutcomes;
        public int lastStepOutcome = 0; // 0=无动作, 1=正确进食, 2=正确避毒, -1=错误/扣分
        public static final double METABOLIC_COST_PER_STEP = 1.0;
        public static final int CORRELATION_WINDOW = 2;
        private int currentStep = 0;
        public int getCurrentStep() { return currentStep; }
        public void resetRoundEvaluationState() {
            evaluatedInRound = false;
            currentStep = 0;
            stepOutcomes = null;
        }
        private int[][][] lastActivatedStep;

        public void step(Environment env) {
            resetActivity();
            lastStepOutcome = 0;
            if (energy <= 0.0) {
                return;
            }
            energy = Math.max(0.0, energy - METABOLIC_COST_PER_STEP);
            Food food = env.currentFood;
            if (food.isNear()) {
                for (int i = 0; i < food.pixels.length && i < visionCells.size(); i++) {
                    if (food.pixels[i]) {
                        visionCells.get(i).potential = Math.max(visionCells.get(i).potential, 2.1);
                    }
                }
            }
            // 短期刺激余韵：保留近期甜味/痛觉电位参与时间关联
            boolean sweetActiveNow = sweetAfterglowSteps > 0;
            boolean painActiveNow = painAfterglowSteps > 0;
            if (sweetActiveNow && sweetCell != null) {
                sweetCell.potential = Math.max(sweetCell.potential, 0.55 * sweetAfterglowSteps / 3.0);
                sweetAfterglowSteps--;
            }
            if (painActiveNow && painCell != null) {
                painCell.potential = Math.max(painCell.potential, 0.55 * painAfterglowSteps / 3.0);
                painAfterglowSteps--;
            }

            // 通过随机连接自发传播3个微步（含距离衰减与延迟）
            double[][][][] pendingPot = new double[3][n][n][n];
            for (int tick = 0; tick < 3; tick++) {
                for (int ix = 0; ix < n; ix++) {
                    for (int iy = 0; iy < n; iy++) {
                        for (int iz = 0; iz < n; iz++) {
                            Cell c = cells[ix][iy][iz];
                            if (tick == 0 && (c.role == CellRole.EAT || c.role == CellRole.MOVE)) {
                                // 咬下与松口细胞不能自己激活，必须由其他细胞激活驱动
                                c.activated = false;
                            } else {
                                if (c.role == CellRole.EAT || c.role == CellRole.MOVE) {
                                c.activated = (c.potential > 0.0 && c.potential >= c.threshold);
                            } else {
                                c.activated = (c.potential >= c.threshold);
                            }
                            }
                        }
                    }
                }
                for (Link l : links) {
                    Cell from = cells[l.fromX][l.fromY][l.fromZ];
                    if (from.activated) {
                        int targetTick = tick + l.delayTicks();
                        if (targetTick < 3) {
                            pendingPot[targetTick][l.toX][l.toY][l.toZ] += l.weight * l.attenuation();
                        }
                        l.activeSignal = true;
                        l.eligibility = 1.0;
                    } else {
                        l.activeSignal = false;
                        l.eligibility *= 0.6;
                    }
                }
                double[][][] nextPot = pendingPot[tick];
                for (int ix = 0; ix < n; ix++) {
                    for (int iy = 0; iy < n; iy++) {
                        for (int iz = 0; iz < n; iz++) {
                            Cell c = cells[ix][iy][iz];
                            if (c.role == CellRole.VISION && food.isNear()) {
                                c.potential = Math.max(c.potential, c.potential * 0.4 + nextPot[ix][iy][iz]);
                            } else {
                                c.potential = c.potential * 0.4 + nextPot[ix][iy][iz];
                            }
                            if (c.role == CellRole.EAT || c.role == CellRole.MOVE) {
                                c.activated = (c.potential > 0.0 && c.potential >= c.threshold);
                            } else {
                                c.activated = (c.potential >= c.threshold);
                            }
                        }
                    }
                }
            }
            // 甜味/苦味感觉细胞的唯一激活条件：前几个时间步内刚吃掉可食/有毒食物
            if (sweetCell != null) {
                sweetCell.activated = sweetActiveNow;
                if (!sweetActiveNow) {
                    sweetCell.potential = 0.0;
                }
            }
            if (painCell != null) {
                painCell.activated = painActiveNow;
                if (!painActiveNow) {
                    painCell.potential = 0.0;
                }
            }
            // 当“松口”细胞激活时，驱动“咬下”细胞不激活
            if (moveCell != null && moveCell.activated && eatCell != null) {
                eatCell.activated = false;
                eatCell.potential = 0.0;
            }

            // 释放/更新局部时间相关可塑性（A32）
            applyTemporalCorrelation();

            boolean doEat = eatCell != null && eatCell.activated;
            boolean doMoveLeft = moveCell != null && moveCell.activated;
            boolean doMoveRight = moveRightCell != null && moveRightCell.activated;
            int moveDir = (doMoveRight ? 1 : 0) - (doMoveLeft ? 1 : 0); // -1=左移, 0=居中, +1=右移
            boolean hasDirectionalMove = (moveRightCell != null);
            boolean doMove = hasDirectionalMove ? (moveDir != 0) : doMoveLeft;

            if (food.isNear()) {
                if (!food.toxic) {
                    goodFoodOpportunities++;
                } else {
                    toxicFoodOpportunities++;
                }
                boolean canReach = hasDirectionalMove ? (moveDir == food.lane) : ((food.lane == 0) || doMoveLeft);
                if (doEat && canReach) {
                    env.lastAction = food.lane == 0 ? "进食" : (food.lane < 0 ? "左移进食" : "右移进食");
                    if (!food.toxic) {
                        double gain = food.lane == 0 ? 12.0 : 14.0;
                        fitness += gain;
                        eatGoodFitness += gain;
                        energy += gain;
                        eatGoodCount++;
                        if (sweetCell != null) {
                            sweetCell.potential = 1.5;
                            sweetCell.activated = true;
                        }
                        sweetAfterglowSteps = 3;
                        lastStepOutcome = 1;
                        env.lastFeedback = food.lane == 0 ? "甜味(+12,食物消失)" : "甜味(+14,食物消失)";
                    } else {
                        fitness -= 12.0;
                        penaltyFitness += 12.0;
                        energy = Math.max(0.0, energy - 12.0);
                        eatToxicCount++;
                        if (painCell != null) {
                            painCell.potential = 1.5;
                            painCell.activated = true;
                        }
                        painAfterglowSteps = 3;
                        lastStepOutcome = -1;
                        env.lastFeedback = "痛觉(-12,食物消失)";
                    }
                } else if (doEat) {
                    env.lastAction = "偏位空咬";
                    fitness -= 1.0;
                    penaltyFitness += 1.0;
                    lastStepOutcome = -1;
                    env.lastFeedback = "未对准(-1)";
                } else if (doMove) {
                    boolean dodgedToxic = !hasDirectionalMove || (moveDir != food.lane);
                    env.lastAction = moveDir < 0 ? "左移躲避" : (moveDir > 0 ? "右移躲避" : "躲避");
                    if (food.toxic && dodgedToxic) {
                        fitness += 6.0;
                        avoidToxicFitness += 6.0;
                        avoidToxicCount++;
                        lastStepOutcome = 2;
                        env.lastFeedback = "定向避毒(+6)";
                    } else if (food.toxic) {
                        fitness -= 2.0;
                        penaltyFitness += 2.0;
                        env.lastFeedback = "误撞毒物(-2)";
                    } else {
                        fitness -= 2.0;
                        penaltyFitness += 2.0;
                        env.lastFeedback = "错过(-2)";
                    }
                } else {
                    env.lastAction = "静息";
                    if (!food.toxic) {
                        fitness -= 2.0;
                        penaltyFitness += 2.0;
                        env.lastFeedback = "饥饿(-2)";
                    } else {
                        fitness += 1.0;
                        avoidToxicFitness += 1.0;
                        env.lastFeedback = "安全(+1)";
                    }
                }
            } else {
                env.lastAction = doEat ? "空咬" : (moveDir < 0 ? "左移" : (moveDir > 0 ? "右移" : (doMove ? "游走" : "静息")));
                if (doEat) {
                    fitness -= 0.5;
                    penaltyFitness += 0.5;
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

        private void applyTemporalCorrelation() {
            currentStep++;
            if (lastActivatedStep == null || lastActivatedStep.length != n) {
                lastActivatedStep = new int[n][n][n];
                for (int ix = 0; ix < n; ix++) {
                    for (int iy = 0; iy < n; iy++) {
                        java.util.Arrays.fill(lastActivatedStep[ix][iy], -999);
                    }
                }
            }
            List<int[]> activeNow = new ArrayList<>();
            List<int[]> activeRecent = new ArrayList<>();
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        if (cells[ix][iy][iz].activated) {
                            lastActivatedStep[ix][iy][iz] = currentStep;
                            activeNow.add(new int[]{ix, iy, iz});
                        }
                        if (currentStep - lastActivatedStep[ix][iy][iz] <= CORRELATION_WINDOW) {
                            activeRecent.add(new int[]{ix, iy, iz});
                        }
                    }
                }
            }

            // 更新现有连接：时间相关则增强，不相关则衰减直到消失
            java.util.Iterator<Link> it = links.iterator();
            while (it.hasNext()) {
                Link l = it.next();
                int tFrom = lastActivatedStep[l.fromX][l.fromY][l.fromZ];
                int tTo = lastActivatedStep[l.toX][l.toY][l.toZ];
                boolean correlated = tFrom >= 0 && tTo >= 0
                        && Math.abs(tFrom - tTo) <= CORRELATION_WINDOW
                        && (currentStep - Math.max(tFrom, tTo) <= CORRELATION_WINDOW);
                if (correlated) {
                    if (l.weight >= 0) {
                        l.weight = Math.min(3.0, l.weight + 0.02);
                    } else {
                        l.weight = Math.max(-3.0, l.weight - 0.02);
                    }
                } else if (l.baseWeight == 0.0) {
                    if (l.weight > 0) {
                        l.weight = Math.max(0.0, l.weight - 0.002);
                        if (l.weight <= 0.0) {
                            it.remove();
                        }
                    } else {
                        l.weight = Math.min(0.0, l.weight + 0.002);
                        if (l.weight >= 0.0) {
                            it.remove();
                        }
                    }
                }
            }

            // 任意两个在时间窗口内同时被激活的神经元，若无连接则无条件创建连接
            for (int[] a : activeNow) {
                for (int[] b : activeRecent) {
                    if (a[0] == b[0] && a[1] == b[1] && a[2] == b[2]) {
                        continue;
                    }
                    if (links.size() < 120 && !hasLink(a[0], a[1], a[2], b[0], b[1], b[2])) {
                        Link tl = new Link(a[0], a[1], a[2], b[0], b[1], b[2], 0.01);
                        tl.baseWeight = 0.0;
                        links.add(tl);
                    }
                }
            }
        }

        private boolean hasLink(int fx, int fy, int fz, int tx, int ty, int tz) {
            for (Link l : links) {
                if (l.fromX == fx && l.fromY == fy && l.fromZ == fz
                        && l.toX == tx && l.toY == ty && l.toZ == tz) {
                    return true;
                }
            }
            return false;
        }

        public void beginEvaluation(int steps) {
            fitness = 0.0;
            eatGoodFitness = 0.0;
            avoidToxicFitness = 0.0;
            penaltyFitness = 0.0;
            evaluatedInRound = false;
            energy = 100.0;
            eatGoodCount = 0;
            eatToxicCount = 0;
            avoidToxicCount = 0;
            goodFoodOpportunities = 0;
            toxicFoodOpportunities = 0;
            sweetAfterglowSteps = 0;
            painAfterglowSteps = 0;
            currentStep = 0;
            lastActivatedStep = null;
            links.removeIf(l -> l.baseWeight == 0.0);
            for (Link l : links) {
                l.weight = l.baseWeight;
                l.eligibility = 0.0;
            }
            stepOutcomes = new int[steps];
        }

        public void finishEvaluation(int totalSteps, int survivedSteps) {
            if (energy <= 0.0) {
                double starvePenalty = (totalSteps - survivedSteps) * 0.2 + 5.0;
                fitness -= starvePenalty;
                penaltyFitness += starvePenalty;
            }
            evaluatedInRound = true;
        }

        public void evaluate(int steps) {
            evaluate(steps, System.nanoTime());
        }

        public void evaluate(int steps, long roundSeed) {
            beginEvaluation(steps);
            lastEnv.reset(roundSeed);
            Environment env = lastEnv;
            int survivedSteps = 0;
            for (int s = 0; s < steps; s++) {
                if (energy <= 0.0) {
                    break;
                }
                step(env);
                stepOutcomes[s] = lastStepOutcome;
                survivedSteps++;
                env.advanceStep();
            }
            finishEvaluation(steps, survivedSteps);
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

        fitnessBarPanel = new FitnessBarPanel();
        fitnessBarPanel.setPreferredSize(new Dimension(210, 0));
        fitnessBarPanel.setOnDoubleClickSelect(idx -> {
            if (organismSlider != null) {
                organismSlider.setValue(idx);
            }
        });
        this.getContentPane().add(fitnessBarPanel, BorderLayout.WEST);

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

        if (leftPanel != null) {
            leftPanel.setOnDoubleClickSelect(idx -> {
                if (organismSlider != null) {
                    organismSlider.setValue(idx);
                }
            });
        }
        initBottomPanel();
        loadOrInitPopulation();

        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
            if (e.getID() != java.awt.event.KeyEvent.KEY_PRESSED || !this.isActive()) {
                return false;
            }
            if (e.getSource() instanceof JTextField) {
                return false;
            }
            int count = (population != null && !population.isEmpty()) ? population.size() : POPULATION_SIZE;
            int cols = (int) Math.ceil(Math.sqrt(count));
            int newIdx = selectedOrganismIndex;
            switch (e.getKeyCode()) {
                case java.awt.event.KeyEvent.VK_LEFT:
                    newIdx = Math.max(1, selectedOrganismIndex - 1);
                    break;
                case java.awt.event.KeyEvent.VK_RIGHT:
                    newIdx = Math.min(count, selectedOrganismIndex + 1);
                    break;
                case java.awt.event.KeyEvent.VK_UP:
                    newIdx = Math.max(1, selectedOrganismIndex - cols);
                    break;
                case java.awt.event.KeyEvent.VK_DOWN:
                    newIdx = Math.min(count, selectedOrganismIndex + cols);
                    break;
                default:
                    return false;
            }
            if (newIdx != selectedOrganismIndex && organismSlider != null) {
                organismSlider.setValue(newIdx);
            }
            return true;
        });

        this.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        this.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (evolutionTimer != null && evolutionTimer.isRunning()) {
                    evolutionTimer.stop();
                }
                saveCurrentState(true);
                javax.swing.Timer exitTimer = new javax.swing.Timer(1000, evt -> {
                    dispose();
                    System.exit(0);
                });
                exitTimer.setRepeats(false);
                exitTimer.start();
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

        JLabel orgLabel = new JLabel("个体序号:");
        orgLabel.setForeground(Color.WHITE);
        orgLabel.setFont(new Font("微软雅黑", Font.PLAIN, 13));
        organismSlider = new JSlider(1, POPULATION_SIZE, 1);
        organismSlider.setBackground(new Color(30, 35, 45));
        organismSlider.setPreferredSize(new Dimension(120, 22));

        startBtn.addActionListener(e -> startEvolution());
        pauseBtn.addActionListener(e -> togglePause());
        stepBtn.addActionListener(e -> stepDemo());
        saveBtn.addActionListener(e -> saveCurrentState(true));
        speedSlider.addChangeListener(e -> {
            if (evolutionTimer != null) {
                evolutionTimer.setDelay(calcTimerDelay());
            }
        });
        organismSlider.addChangeListener(e -> {
            selectedOrganismIndex = organismSlider.getValue();
            Organism selected = getSelectedOrganism();
            if (selected != null && leftPanel != null) {
                leftPanel.ensureSelectedInView(selectedOrganismIndex);
                leftPanel.updateView(selected, demoEnvironment, generation,
                        selectedOrganismIndex, Math.max(1, population.size()));
            }
            if (fitnessBarPanel != null) {
                fitnessBarPanel.setSelectedIndex(selectedOrganismIndex);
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
        bottomPanel.add(orgLabel);
        bottomPanel.add(organismSlider);
        this.getContentPane().add(bottomPanel, BorderLayout.SOUTH);
    }

    private int calcTimerDelay() {
        int val = speedSlider.getValue();
        if (val >= speedSlider.getMaximum()) {
            return 1; // 极速模式：模型与显示分离，高频推进模型
        }
        if (val <= 35) {
            return 850 - val * 15; // 慢速区：835ms ~ 325ms，清晰展示单步时间推进与细胞/连接激活态
        }
        return Math.max(10, 300 - (val - 35) * 4);
    }

    public boolean isTurboMode() {
        return speedSlider != null && speedSlider.getValue() >= speedSlider.getMaximum();
    }

    public FitnessBarPanel getFitnessBarPanel() { return fitnessBarPanel; }
    public Cell3DPanel getLeftPanel() { return leftPanel; }
    public JPanel getRightPanel() { return rightPanel; }
    private void updateLeftPanelView() {
        Organism selected = getSelectedOrganism();
        int popCount = (population != null && !population.isEmpty()) ? population.size() : POPULATION_SIZE;
        boolean singleStepMode = (speedSlider != null && speedSlider.getValue() <= 5 && selectedStepEnv != null);
        leftPanel.setSingleStepObserveMode(singleStepMode);
        leftPanel.setPopulation(population, currentEvalIndex);
        leftPanel.updateView(selected, demoEnvironment, generation, selectedOrganismIndex, popCount);
    }

    public JTextArea getOutputArea() { return outputArea; }
    public JPanel getBottomPanel() { return bottomPanel; }
    public JTextField getDimensionField() { return dimensionField; }
    public JButton getStartBtn() { return startBtn; }
    public JButton getPauseBtn() { return pauseBtn; }
    public JButton getStepBtn() { return stepBtn; }
    public JButton getSaveBtn() { return saveBtn; }
    public JSlider getSpeedSlider() { return speedSlider; }
    public JSlider getOrganismSlider() { return organismSlider; }
    public Organism getSelectedOrganism() {
        if (population != null && !population.isEmpty()) {
            int idx = Math.max(0, Math.min(population.size() - 1, selectedOrganismIndex - 1));
            return population.get(idx);
        }
        return bestOrganism;
    }
    public Organism getBestOrganism() { return bestOrganism; }
    public int getGeneration() { return generation; }
    public int getDimension() { return n; }
    public Environment getDemoEnvironment() { return demoEnvironment; }
    public int getTimerDelayForTest() { return calcTimerDelay(); }
    public void setLastTurboRefreshMsForTest(long ms) { this.lastTurboRefreshMs = ms; }
    public void tickForTest() { onEvolutionTick(); }
    public void runOneGenerationForTest(boolean advanceDemo) { runOneGeneration(advanceDemo); }
    public List<Organism> getPopulationForTest() { return population; }
    public void stepDemoForTest() { stepDemo(); }
    public void startNewEvaluationRoundForTest() {
        currentEvalIndex = 0;
        for (Organism org : population) {
            org.resetRoundEvaluationState();
        }
        updateFitnessBarPanel(population);
    }
    public void evaluateNextOrganismForTest() { evaluateNextOrganismInRound(); }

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
        if (loadPopulationFromFile(new File(EvolutionData.DEFAULT_FILE))) {
            return;
        }
        initFreshPopulation();
    }

    public boolean loadPopulationFromFile(File dataFile) {
        try {
            EvolutionData loaded = EvolutionData.load(dataFile);
            if (loaded != null) {
                this.n = loaded.dimension;
                this.generation = loaded.generation;
                suppressDimReset = true;
                if (dimensionField != null) {
                    dimensionField.setText(String.valueOf(this.n));
                }
                suppressDimReset = false;

                population.clear();
                if (!loaded.eliteRecords.isEmpty()) {
                    List<Organism> elites = new ArrayList<>(loaded.eliteRecords.size());
                    for (int i = 0; i < loaded.eliteRecords.size(); i++) {
                        EvolutionData.OrganismRecord rec = loaded.eliteRecords.get(i);
                        Organism org = restoreOrganismFromRecords(rec.cellRecords, rec.linkRecords, rec.fitness);
                        org.lineageId = i;
                        elites.add(org);
                    }
                    bestOrganism = elites.get(0);
                    int copiesPerElite = Math.max(1, POPULATION_SIZE / elites.size());
                    for (int i = 0; i < elites.size(); i++) {
                        Organism elite = elites.get(i);
                        for (int c = 0; c < copiesPerElite && population.size() < POPULATION_SIZE; c++) {
                            Organism copy = (c == 0) ? elite : elite.mutateCopy(CELL_SPACING, random, random.nextDouble() < 0.15);
                            copy.lineageId = i;
                            population.add(copy);
                        }
                    }
                    int extraIdx = 0;
                    while (population.size() < POPULATION_SIZE) {
                        int parentIdx = extraIdx % elites.size();
                        Organism copy = elites.get(parentIdx).mutateCopy(CELL_SPACING, random, random.nextDouble() < 0.15);
                        copy.lineageId = parentIdx;
                        population.add(copy);
                        extraIdx++;
                    }
                } else {
                    Organism restored = restoreOrganismFromRecords(loaded.cellRecords, loaded.linkRecords, loaded.bestFitness);
                    restored.lineageId = 0;
                    bestOrganism = restored;
                    population.add(restored);
                    while (population.size() < POPULATION_SIZE) {
                        Organism copy = restored.mutateCopy(CELL_SPACING, random);
                        copy.lineageId = 0;
                        population.add(copy);
                    }
                }
                demoEnvironment.reset();
                currentEvalIndex = 0;
                for (Organism org : population) {
                    org.resetRoundEvaluationState();
                }
                updateLeftPanelView();
                updateFitnessBarPanel(population);
                appendOutput(String.format("已从 %s 恢复演化状态：第 %d 代，维边长 n = %d，最高适应度 = %.1f（加载优胜个体 %d 个，群体总数 %d）。",
                        dataFile.getName(), generation, n, bestOrganism.fitness,
                        loaded.eliteRecords.isEmpty() ? 1 : loaded.eliteRecords.size(), population.size()));
                return true;
            }
        } catch (Exception ex) {
            appendOutput("读取历史演化数据失败，将重新初始化：" + ex.getMessage());
        }
        return false;
    }

    private Organism restoreOrganismFromRecords(List<EvolutionData.CellRecord> cellRecords,
                                                List<EvolutionData.LinkRecord> linkRecords,
                                                double fitness) {
        Organism restored = new Organism(this.n, CELL_SPACING);
        for (EvolutionData.CellRecord rec : cellRecords) {
            if (rec.ix >= 0 && rec.ix < n && rec.iy >= 0 && rec.iy < n && rec.iz >= 0 && rec.iz < n) {
                Cell c = restored.cells[rec.ix][rec.iy][rec.iz];
                c.role = CellRole.valueOf(rec.roleName);
                c.threshold = rec.threshold;
            }
        }
        restored.rebuildOrganReferences();
        for (EvolutionData.LinkRecord lr : linkRecords) {
            restored.links.add(new Link(lr.fromX, lr.fromY, lr.fromZ, lr.toX, lr.toY, lr.toZ, lr.weight));
        }
        restored.fitness = fitness;
        return restored;
    }

    private void initFreshPopulation() {
        generation = 0;
        currentEvalIndex = 0;
        population.clear();
        for (int i = 0; i < POPULATION_SIZE; i++) {
            population.add(Organism.createRandom(n, CELL_SPACING, random));
        }
        bestOrganism = population.get(0);
        demoEnvironment.reset();
        updateLeftPanelView();
        updateFitnessBarPanel(population);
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
        if (isTurboMode()) {
            // 极速模式：模型与显示分离，跳过每一步显示，仅每秒刷新显示一次
            long tickStart = System.currentTimeMillis();
            if (lastTurboRefreshMs == 0L) {
                lastTurboRefreshMs = tickStart;
            }
            int batch = 0;
            do {
                runOneGeneration(false, false);
                batch++;
            } while (batch < 20 && System.currentTimeMillis() - tickStart < 25);

            long now = System.currentTimeMillis();
            if (now - lastTurboRefreshMs >= 1000L) {
                lastTurboRefreshMs = now;
                int jump = 3 + random.nextInt(5);
                for (int j = 0; j < jump; j++) {
                    demoEnvironment.advanceStep();
                }
                if (bestOrganism != null) {
                    bestOrganism.step(demoEnvironment);
                    updateLeftPanelView();
                }
                if (fitnessBarPanel != null && !lastCompletedRoundEntries.isEmpty()) {
                    fitnessBarPanel.updateEntries(lastCompletedRoundEntries, selectedOrganismIndex);
                }
                logGenerationSummary();
            }
            return;
        }
        if (speedSlider.getValue() <= 35 && bestOrganism != null) {
            // 极慢/慢速模式：以时间为步长逐帧推进，仅测试中的个体显示并推进食物
            demoEnvironment.advanceStep();
            if (demoEnvironment.timeStep == 0) {
                selectedStepEnv = null;
                runOneGeneration(false);
                updateFitnessBarPanel(population);
            } else if (speedSlider.getValue() <= 5 && currentEvalIndex == selectedOrganismIndex - 1
                    && currentEvalIndex >= 0 && currentEvalIndex < population.size()) {
                // 最慢模式下，当前选中个体的进度条逐时间步极度放慢推进
                Organism target = population.get(currentEvalIndex);
                if (selectedStepEnv == null) {
                    target.beginEvaluation(STEPS_PER_GEN);
                    selectedStepEnv = new Environment();
                }
                int stepIdx = target.getCurrentStep();
                if (stepIdx < STEPS_PER_GEN && target.energy > 0.0) {
                    target.step(selectedStepEnv);
                    if (target.stepOutcomes != null && stepIdx < target.stepOutcomes.length) {
                        target.stepOutcomes[stepIdx] = target.lastStepOutcome;
                    }
                    selectedStepEnv.advanceStep();
                }
                if (target.getCurrentStep() >= STEPS_PER_GEN || target.energy <= 0.0) {
                    target.finishEvaluation(STEPS_PER_GEN, target.getCurrentStep());
                    selectedStepEnv = null;
                    currentEvalIndex++;
                    updateFitnessBarPanel(population);
                }
            } else {
                selectedStepEnv = null;
                int perStep = Math.max(1, (POPULATION_SIZE + demoEnvironment.maxTimeSteps - 1) / demoEnvironment.maxTimeSteps);
                for (int k = 0; k < perStep && currentEvalIndex < population.size(); k++) {
                    if (speedSlider.getValue() <= 5 && currentEvalIndex == selectedOrganismIndex - 1) {
                        break;
                    }
                    evaluateNextOrganismInRound();
                }
            }
            bestOrganism.step(demoEnvironment);
            updateLeftPanelView();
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

    private void evaluateNextOrganismInRound() {
        if (population == null || currentEvalIndex >= population.size()) {
            return;
        }
        population.get(currentEvalIndex).evaluate(STEPS_PER_GEN);
        currentEvalIndex++;
        updateFitnessBarPanel(population);
    }

    private List<FitnessBarEntry> buildFitnessEntries(List<Organism> sourcePop) {
        List<FitnessBarEntry> entries = new ArrayList<>(sourcePop.size());
        for (int i = 0; i < sourcePop.size(); i++) {
            Organism org = sourcePop.get(i);
            entries.add(new FitnessBarEntry(
                    i + 1,
                    org.evaluatedInRound,
                    org.fitness,
                    org.eatGoodFitness,
                    org.avoidToxicFitness,
                    org.penaltyFitness,
                    org.lineageId
            ));
        }
        return entries;
    }

    private void updateFitnessBarPanel(List<Organism> sourcePop) {
        if (fitnessBarPanel != null && sourcePop != null) {
            fitnessBarPanel.updateEntries(buildFitnessEntries(sourcePop), selectedOrganismIndex);
        }
    }

    private void runOneGeneration(boolean advanceDemo) {
        runOneGeneration(advanceDemo, true);
    }

    private void runOneGeneration(boolean advanceDemo, boolean logOutput) {
        long roundStartNs = System.nanoTime();
        generation++;
        for (int i = currentEvalIndex; i < population.size(); i++) {
            population.get(i).evaluate(STEPS_PER_GEN, currentRoundSeed);
        }
        double totalFitness = 0.0;
        for (Organism org : population) {
            totalFitness += org.fitness;
        }
        double avgFitness = totalFitness / population.size();
        population.sort(Comparator.comparingDouble((Organism o) -> o.fitness).reversed());
        lastCompletedPopulation = new ArrayList<>(population);
        bestOrganism = population.get(0);
        double bestFit = bestOrganism.fitness;
        int bestIdx = 1;
        int worstIdx = population.size();
        double worstFit = population.get(worstIdx - 1).fitness;
        lastCompletedRoundEntries = buildFitnessEntries(population);

        int eliteCount = Math.max(2, POPULATION_SIZE / 5);
        int copiesPerElite = POPULATION_SIZE / eliteCount;
        List<Organism> nextGen = new ArrayList<>(POPULATION_SIZE);
        for (int i = 0; i < eliteCount; i++) {
            Organism elite = population.get(i);
            for (int c = 0; c < copiesPerElite && nextGen.size() < POPULATION_SIZE; c++) {
                Organism child = elite.mutateCopy(CELL_SPACING, random, random.nextDouble() < 0.15);
                child.resetRoundEvaluationState();
                child.lineageId = i;
                nextGen.add(child);
            }
        }
        int extraIdx = 0;
        while (nextGen.size() < POPULATION_SIZE) {
            int parentIdx = extraIdx % eliteCount;
            Organism elite = population.get(parentIdx);
            Organism child = elite.mutateCopy(CELL_SPACING, random, random.nextDouble() < 0.15);
            child.resetRoundEvaluationState();
            child.lineageId = parentIdx;
            nextGen.add(child);
            extraIdx++;
        }
        population = nextGen;
        currentEvalIndex = 0;
        currentRoundSeed = random.nextLong();
        lastRoundMs = (System.nanoTime() - roundStartNs) / 1_000_000.0;
        if (leftPanel != null) {
            leftPanel.updateMetrics(lastRoundMs, bestFit, bestIdx, worstFit, worstIdx);
        }

        if (advanceDemo) {
            int jump = 3 + random.nextInt(5);
            for (int j = 0; j < jump; j++) {
                demoEnvironment.advanceStep();
            }
            bestOrganism.step(demoEnvironment);
            updateLeftPanelView();
            if (fitnessBarPanel != null) {
                fitnessBarPanel.updateEntries(lastCompletedRoundEntries, selectedOrganismIndex);
            }
        }

        if (logOutput) {
            logGenerationSummary(avgFitness);
        } else {
            updateReflexStreak();
        }
    }

    private void updateReflexStreak() {
        if (bestOrganism == null) {
            return;
        }
        double goodEatRate = bestOrganism.goodFoodOpportunities > 0
                ? bestOrganism.eatGoodCount * 100.0 / bestOrganism.goodFoodOpportunities : 0.0;
        double toxicAvoidRate = bestOrganism.toxicFoodOpportunities > 0
                ? (bestOrganism.toxicFoodOpportunities - bestOrganism.eatToxicCount) * 100.0 / bestOrganism.toxicFoodOpportunities : 0.0;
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
    }

    private void logGenerationSummary() {
        double totalFitness = 0.0;
        for (Organism org : population) {
            totalFitness += org.fitness;
        }
        logGenerationSummary(population.isEmpty() ? 0.0 : totalFitness / population.size());
    }

    private void logGenerationSummary(double avgFitness) {
        if (bestOrganism == null) {
            return;
        }
        double goodEatRate = bestOrganism.goodFoodOpportunities > 0
                ? bestOrganism.eatGoodCount * 100.0 / bestOrganism.goodFoodOpportunities : 0.0;
        double toxicAvoidRate = bestOrganism.toxicFoodOpportunities > 0
                ? (bestOrganism.toxicFoodOpportunities - bestOrganism.eatToxicCount) * 100.0 / bestOrganism.toxicFoodOpportunities : 0.0;

        appendOutput(String.format("第 %d 代 | 最优:%.1f 平均:%.1f | 良食进食率:%.0f%% 毒物避开率:%.0f%% | 连接:%d",
                generation, bestOrganism.fitness, avgFitness, goodEatRate, toxicAvoidRate, bestOrganism.links.size()));
        updateReflexStreak();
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
        updateLeftPanelView();

        String foodDesc = (demoEnvironment.currentFood.toxic ? "有毒食物" : "无毒食物")
                + "[" + demoEnvironment.currentFood.laneLabel() + "|" + demoEnvironment.currentFood.phaseLabel() + "]";
        appendOutput(String.format("[单步演示 t=%d/%d] 食物:%s (距离=%.2f) | 动作:%s | 反馈:%s | 能量:%.1f",
                demoEnvironment.timeStep + 1, demoEnvironment.maxTimeSteps,
                foodDesc, demoEnvironment.currentFood.distance,
                demoEnvironment.lastAction, demoEnvironment.lastFeedback, bestOrganism.energy));
    }

    private void saveCurrentState(boolean logMessage) {
        saveElitesToFile(new File(EvolutionData.DEFAULT_FILE), logMessage);
    }

    public int saveElitesToFile(File dataFile, boolean logMessage) {
        List<Organism> source = !lastCompletedPopulation.isEmpty() ? lastCompletedPopulation : population;
        if (source == null || source.isEmpty()) {
            return 0;
        }
        List<Organism> sorted = new ArrayList<>(source);
        sorted.sort(Comparator.comparingDouble((Organism o) -> o.fitness).reversed());
        int totalCount = sorted.size();
        int saveCount = Math.max(1, totalCount / 3);

        EvolutionData data = new EvolutionData();
        data.generation = generation;
        data.dimension = n;
        data.bestFitness = sorted.get(0).fitness;

        for (int i = 0; i < saveCount; i++) {
            Organism org = sorted.get(i);
            EvolutionData.OrganismRecord rec = new EvolutionData.OrganismRecord();
            rec.fitness = org.fitness;
            for (int ix = 0; ix < n; ix++) {
                for (int iy = 0; iy < n; iy++) {
                    for (int iz = 0; iz < n; iz++) {
                        Cell c = org.cells[ix][iy][iz];
                        rec.cellRecords.add(new EvolutionData.CellRecord(ix, iy, iz, c.role.name(), c.threshold));
                    }
                }
            }
            for (Link l : org.links) {
                rec.linkRecords.add(new EvolutionData.LinkRecord(
                        l.fromX, l.fromY, l.fromZ, l.toX, l.toY, l.toZ, l.baseWeight));
            }
            data.eliteRecords.add(rec);
            if (i == 0) {
                data.cellRecords.addAll(rec.cellRecords);
                data.linkRecords.addAll(rec.linkRecords);
            }
        }

        try {
            EvolutionData.save(dataFile, data);
            if (logMessage) {
                appendOutput(String.format("已保存第 %d 代优胜个体：当前个体总数 %d，本次保存 %d 个优胜者至 %s。",
                        generation, totalCount, saveCount, dataFile.getName()));
            }
            if (outputArea != null) {
                Files.write(Paths.get(TEXT_FILE), outputArea.getText().getBytes(StandardCharsets.UTF_8));
            }
            return saveCount;
        } catch (IOException ex) {
            appendOutput("保存失败：" + ex.getMessage());
            return 0;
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
        private int organismIndex = 1;
        private int populationCount = POPULATION_SIZE;
        private List<Organism> population = new ArrayList<>();
        private int testingIndex = 0;
        private java.util.function.IntConsumer onDoubleClickSelect;
        private boolean singleStepObserveMode = false;
        private double roundMs = 0.0;
        private double bestFitness = 0.0;
        private int bestFitnessIndex = 1;
        private double worstFitness = 0.0;
        private int worstFitnessIndex = POPULATION_SIZE;
        private double yaw = Math.toRadians(35);
        private double pitch = Math.toRadians(22);
        private double zoom = 0.9;
        private double panX = 0.0;
        private double panY = 0.0;

        private int lastMouseX;
        private int lastMouseY;
        private boolean draggingLeft = false;
        private boolean draggingMiddle = false;

        private static final double BASE_RADIUS = 16.0;

        Cell3DPanel() {
            MouseAdapter mouseHandler = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                            && population != null && !population.isEmpty()) {
                        int count = population.size();
                        int cols = (int) Math.ceil(Math.sqrt(count));
                        int rows = (int) Math.ceil(count / (double) cols);
                        int topMargin = 54;
                        int bottomMargin = 32;
                        int sideMargin = 10;
                        double cellW = Math.max(30.0, (getWidth() - sideMargin * 2.0) / cols);
                        double cellH = Math.max(30.0, (getHeight() - topMargin - bottomMargin) / rows);
                        double zoomOriginX = getWidth() / 2.0;
                        double zoomOriginY = (topMargin + getHeight() - bottomMargin) / 2.0;

                        int bestIdx = -1;
                        double bestDist = Double.MAX_VALUE;
                        for (int i = 0; i < count; i++) {
                            double baseCx = sideMargin + (i % cols + 0.5) * cellW;
                            double baseCy = topMargin + (i / cols + 0.5) * cellH;
                            double cx = zoomOriginX + (baseCx - zoomOriginX) * zoom + panX;
                            double cy = zoomOriginY + (baseCy - zoomOriginY) * zoom + panY;
                            double d = Math.hypot(e.getX() - cx, e.getY() - cy);
                            if (d < bestDist) {
                                bestDist = d;
                                bestIdx = i;
                            }
                        }
                        if (bestIdx >= 0 && onDoubleClickSelect != null) {
                            onDoubleClickSelect.accept(bestIdx + 1);
                        }
                    }
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        draggingLeft = true;
                        lastMouseX = e.getX();
                        lastMouseY = e.getY();
                    } else if (SwingUtilities.isMiddleMouseButton(e)) {
                        draggingMiddle = true;
                        lastMouseX = e.getX();
                        lastMouseY = e.getY();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        draggingLeft = false;
                    }
                    if (SwingUtilities.isMiddleMouseButton(e)) {
                        draggingMiddle = false;
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (!draggingLeft && !draggingMiddle) {
                        return;
                    }
                    int dx = e.getX() - lastMouseX;
                    int dy = e.getY() - lastMouseY;
                    lastMouseX = e.getX();
                    lastMouseY = e.getY();

                    if (draggingLeft) {
                        yaw -= dx * 0.01;
                        pitch += dy * 0.01;
                    } else if (draggingMiddle) {
                        panX += dx;
                        panY += dy;
                    }
                    repaint();
                }
            };
            this.addMouseListener(mouseHandler);
            this.addMouseMotionListener(mouseHandler);

            this.addMouseWheelListener((MouseWheelEvent e) -> {
                double oldZoom = zoom;
                int rotation = e.getWheelRotation();
                if (rotation < 0) {
                    zoom *= Math.pow(1.1, -rotation);
                } else if (rotation > 0) {
                    zoom /= Math.pow(1.1, rotation);
                }
                if (population != null && population.size() > 1 && getWidth() > 0 && getHeight() > 0) {
                    int count = population.size();
                    int cols = (int) Math.ceil(Math.sqrt(count));
                    int rows = (int) Math.ceil(count / (double) cols);
                    int topMargin = 54;
                    int bottomMargin = 32;
                    int sideMargin = 10;
                    double cellW = Math.max(30.0, (getWidth() - sideMargin * 2.0) / cols);
                    double cellH = Math.max(30.0, (getHeight() - topMargin - bottomMargin) / rows);
                    double zoomOriginX = getWidth() / 2.0;
                    double zoomOriginY = (topMargin + getHeight() - bottomMargin) / 2.0;
                    int selIdx = Math.max(0, Math.min(count - 1, organismIndex - 1));
                    double selBaseX = sideMargin + (selIdx % cols + 0.5) * cellW;
                    double selBaseY = topMargin + (selIdx / cols + 0.5) * cellH;
                    panX += (selBaseX - zoomOriginX) * (oldZoom - zoom);
                    panY += (selBaseY - zoomOriginY) * (oldZoom - zoom);
                    ensureSelectedInView(organismIndex);
                }
                repaint();
            });
        }

        public void updateMetrics(double roundMs, double bestFitness, int bestFitnessIndex,
                                  double worstFitness, int worstFitnessIndex) {
            this.roundMs = roundMs;
            this.bestFitness = bestFitness;
            this.bestFitnessIndex = bestFitnessIndex;
            this.worstFitness = worstFitness;
            this.worstFitnessIndex = worstFitnessIndex;
        }

        public void setSingleStepObserveMode(boolean singleStepObserveMode) {
            this.singleStepObserveMode = singleStepObserveMode;
        }

        public void setOnDoubleClickSelect(java.util.function.IntConsumer onDoubleClickSelect) {
            this.onDoubleClickSelect = onDoubleClickSelect;
        }

        public void ensureSelectedInView(int targetIndex) {
            if (population == null || population.size() <= 1 || getWidth() <= 0 || getHeight() <= 0) {
                return;
            }
            int count = population.size();
            int cols = (int) Math.ceil(Math.sqrt(count));
            int rows = (int) Math.ceil(count / (double) cols);
            int topMargin = 54;
            int bottomMargin = 32;
            int sideMargin = 10;
            double cellW = Math.max(30.0, (getWidth() - sideMargin * 2.0) / cols);
            double cellH = Math.max(30.0, (getHeight() - topMargin - bottomMargin) / rows);
            double zoomOriginX = getWidth() / 2.0;
            double zoomOriginY = (topMargin + getHeight() - bottomMargin) / 2.0;

            int selIdx = Math.max(0, Math.min(count - 1, targetIndex - 1));
            double baseCx = sideMargin + (selIdx % cols + 0.5) * cellW;
            double baseCy = topMargin + (selIdx / cols + 0.5) * cellH;
            double cx = zoomOriginX + (baseCx - zoomOriginX) * zoom + panX;
            double cy = zoomOriginY + (baseCy - zoomOriginY) * zoom + panY;

            double padX = Math.min(40.0, cellW * 0.4);
            double padY = Math.min(40.0, cellH * 0.4);
            if (cx < sideMargin + padX) {
                panX += (sideMargin + padX) - cx;
            } else if (cx > getWidth() - sideMargin - padX) {
                panX -= cx - (getWidth() - sideMargin - padX);
            }
            if (cy < topMargin + padY) {
                panY += (topMargin + padY) - cy;
            } else if (cy > getHeight() - bottomMargin - padY) {
                panY -= cy - (getHeight() - bottomMargin - padY);
            }
        }

        public void setPopulation(List<Organism> population, int testingIndex) {
            this.population = population != null ? new ArrayList<>(population) : new ArrayList<>();
            this.testingIndex = testingIndex;
        }

        public void updateView(Organism organism, Environment environment, int generation) {
            updateView(organism, environment, generation, 1, POPULATION_SIZE);
        }

        public void updateView(Organism organism, Environment environment, int generation,
                               int organismIndex, int populationCount) {
            this.organism = organism;
            this.environment = environment;
            this.generation = generation;
            this.organismIndex = Math.max(1, organismIndex);
            this.populationCount = Math.max(1, populationCount);
            repaint();
        }

        public double getYaw() { return yaw; }
        public double getPitch() { return pitch; }
        public double getZoom() { return zoom; }
        public double getPanX() { return panX; }
        public double getPanY() { return panY; }
        public Organism getOrganismForTest() { return organism; }

        public Point2D.Double project3D(double x, double y, double z,
                                         double centerX, double centerY,
                                         double cosY, double sinY, double cosP, double sinP) {
            return project3D(x, y, z, centerX, centerY, cosY, sinY, cosP, sinP, zoom);
        }

        public Point2D.Double project3D(double x, double y, double z,
                                         double centerX, double centerY,
                                         double cosY, double sinY, double cosP, double sinP, double scale) {
            double x1 = x * cosY + z * sinY;
            double z1 = -x * sinY + z * cosY;
            double y2 = y * cosP - z1 * sinP;
            return new Point2D.Double(centerX + x1 * scale, centerY + y2 * scale);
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

            double cosY = Math.cos(yaw);
            double sinY = Math.sin(yaw);
            double cosP = Math.cos(pitch);
            double sinP = Math.sin(pitch);

            if (population == null || population.size() <= 1) {
                double centerX = getWidth() / 2.0 + panX;
                double centerY = getHeight() / 2.0 - 20.0 + panY;
                drawEnvironmentAndOrgans(g2, centerX, centerY, cosY, sinY, cosP, sinP);
                drawLinks(g2, centerX, centerY, cosY, sinY, cosP, sinP);
                drawCells(g2, centerX, centerY, cosY, sinY, cosP, sinP);
                drawBrainWireframe(g2, organism.n, centerX, centerY, cosY, sinY, cosP, sinP, zoom, true);
                drawOverlayLegend(g2);
                return;
            }

            int count = population.size();
            int cols = (int) Math.ceil(Math.sqrt(count));
            int rows = (int) Math.ceil(count / (double) cols);
            int topMargin = 54;
            int bottomMargin = 32;
            int sideMargin = 10;
            double cellW = Math.max(30.0, (getWidth() - sideMargin * 2.0) / cols);
            double cellH = Math.max(30.0, (getHeight() - topMargin - bottomMargin) / rows);
            double baseSpan = Math.max(1.0, organism.n * CELL_SPACING * 2.3);
            double cellScale = Math.min(cellW, cellH) / baseSpan * zoom;
            double zoomOriginX = getWidth() / 2.0;
            double zoomOriginY = (topMargin + getHeight() - bottomMargin) / 2.0;

            for (int i = 0; i < count; i++) {
                Organism org = population.get(i);
                int r = i / cols;
                int c = i % cols;
                double baseCx = sideMargin + (c + 0.5) * cellW;
                double baseCy = topMargin + (r + 0.5) * cellH;
                double cx = zoomOriginX + (baseCx - zoomOriginX) * zoom + panX;
                double cy = zoomOriginY + (baseCy - zoomOriginY) * zoom + panY;
                boolean isSelected = (i == organismIndex - 1);
                boolean isTesting = (i == testingIndex);
                Environment orgEnv = (isTesting && environment != null) ? environment : org.lastEnv;

                drawFoodOnPlane(g2, isTesting ? orgEnv : null, org.n, cx, cy, cosY, sinY, cosP, sinP, cellScale);
                if (isSelected) {
                    drawOrgansOnBottomScaled(g2, org, cx, cy, cosY, sinY, cosP, sinP, cellScale);
                    drawSelectedBrainScaled(g2, org, cx, cy, cosY, sinY, cosP, sinP, cellScale);
                    drawBrainWireframe(g2, org.n, cx, cy, cosY, sinY, cosP, sinP, cellScale, true);
                } else {
                    drawBrainWireframe(g2, org.n, cx, cy, cosY, sinY, cosP, sinP, cellScale, false);
                }
            }
            drawOverlayLegend(g2);
        }

        private void drawBrainWireframe(Graphics2D g2, int dim, double centerX, double centerY,
                                        double cosY, double sinY, double cosP, double sinP,
                                        double scale, boolean highlighted) {
            double half = Math.max(0.5, (dim - 1) / 2.0 + 0.35) * CELL_SPACING;
            Point2D.Double[] pts = new Point2D.Double[8];
            int idx = 0;
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    for (int sz = -1; sz <= 1; sz += 2) {
                        pts[idx++] = project3D(sx * half, sy * half, sz * half,
                                centerX, centerY, cosY, sinY, cosP, sinP, scale);
                    }
                }
            }
            int[][] edges = {
                {0, 1}, {2, 3}, {4, 5}, {6, 7},
                {0, 2}, {1, 3}, {4, 6}, {5, 7},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}
            };
            g2.setStroke(new BasicStroke(highlighted ? 2.0f : 0.9f));
            g2.setColor(highlighted ? new Color(255, 220, 60, 230) : new Color(90, 115, 145, 140));
            for (int[] e : edges) {
                g2.draw(new Line2D.Double(pts[e[0]], pts[e[1]]));
            }
        }

        private void drawFoodOnPlane(Graphics2D g2, Environment env, int dim, double centerX, double centerY,
                                     double cosY, double sinY, double cosP, double sinP, double scale) {
            double halfExtent = ((dim - 1) / 2.0 + 0.8) * CELL_SPACING;
            double planeY = ((dim - 1) / 2.0 + 1.45) * CELL_SPACING;
            Point2D.Double p1 = project3D(-halfExtent, planeY, -halfExtent, centerX, centerY, cosY, sinY, cosP, sinP, scale);
            Point2D.Double p2 = project3D(halfExtent, planeY, -halfExtent, centerX, centerY, cosY, sinY, cosP, sinP, scale);
            Point2D.Double p3 = project3D(halfExtent, planeY, halfExtent, centerX, centerY, cosY, sinY, cosP, sinP, scale);
            Point2D.Double p4 = project3D(-halfExtent, planeY, halfExtent, centerX, centerY, cosY, sinY, cosP, sinP, scale);

            Path2D.Double plane = new Path2D.Double();
            plane.moveTo(p1.x, p1.y);
            plane.lineTo(p2.x, p2.y);
            plane.lineTo(p3.x, p3.y);
            plane.lineTo(p4.x, p4.y);
            plane.closePath();
            g2.setColor(new Color(32, 46, 62, 130));
            g2.fill(plane);
            g2.setStroke(new BasicStroke(0.8f));
            g2.setColor(new Color(75, 110, 140, 160));
            g2.draw(plane);

            if (env != null && env.currentFood != null && !env.currentFood.disappeared) {
                Food food = env.currentFood;
                double foodX = food.lane * halfExtent * 0.55;
                double foodZ = -halfExtent * 0.85 + food.progress * halfExtent * 1.7;
                Point2D.Double fp = project3D(foodX, planeY, foodZ, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                double pixSize = Math.max(1.5, 6.0 * scale);
                Color foodColor = food.toxic ? new Color(231, 76, 60) : new Color(46, 204, 113);
                for (int i = 0; i < food.pixels.length; i++) {
                    int col = i % 3;
                    int row = i / 3;
                    double ox = (col - 1.5) * pixSize;
                    double oy = (row - 1.5) * pixSize;
                    g2.setColor(food.pixels[i] ? foodColor : new Color(60, 70, 85));
                    g2.fillRect((int) (fp.x + ox), (int) (fp.y + oy),
                            (int) Math.max(1, pixSize - 0.5), (int) Math.max(1, pixSize - 0.5));
                }
            }
        }

        private void drawOrgansOnBottomScaled(Graphics2D g2, Organism org, double centerX, double centerY,
                                              double cosY, double sinY, double cosP, double sinP, double scale) {
            double halfExtent = ((org.n - 1) / 2.0 + 0.65) * CELL_SPACING;
            double organY = ((org.n - 1) / 2.0 + 0.55) * CELL_SPACING;
            double pixStep = Math.max(8.0, CELL_SPACING * 0.25);
            g2.setFont(new Font("微软雅黑", Font.PLAIN, 9));

            // 1. 视觉点阵 (3x3) 及与脑内视觉细胞的连线
            Point2D.Double visCenter = project3D(-halfExtent * 0.55, organY, 0, centerX, centerY, cosY, sinY, cosP, sinP, scale);
            for (int i = 0; i < org.visionCells.size() && i < 9; i++) {
                int col = i % 3;
                int row = i / 3;
                double ox = -halfExtent * 0.55 + (col - 1) * pixStep;
                double oz = (row - 1) * pixStep;
                Point2D.Double op = project3D(ox, organY, oz, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                Cell vc = org.visionCells.get(i);
                Point2D.Double bp = project3D(vc.x, vc.y, vc.z, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                g2.setStroke(new BasicStroke(vc.activated ? 1.2f : 0.6f));
                g2.setColor(vc.activated ? new Color(0, 230, 255, 220) : new Color(41, 128, 185, 110));
                g2.draw(new Line2D.Double(op, bp));
                int sz = Math.max(3, (int) (4.0 * scale));
                g2.fillRect((int) op.x - sz / 2, (int) op.y - sz / 2, sz, sz);
            }
            g2.setColor(new Color(120, 220, 255));
            g2.drawString("视觉", (int) visCenter.x - 10, (int) visCenter.y + 12);

            // 2. 咬、松口、甜、苦/痛等输入输出细胞及连线
            Cell[] organCells = {org.eatCell, org.moveCell, org.sweetCell, org.painCell};
            String[] organLabels = {"咬", "松口", "甜", "苦/痛"};
            Color[] organColors = {
                new Color(255, 225, 60),
                new Color(210, 120, 255),
                new Color(46, 240, 130),
                new Color(255, 80, 80)
            };
            for (int i = 0; i < organCells.length; i++) {
                Cell oc = organCells[i];
                if (oc == null) {
                    continue;
                }
                double ox = halfExtent * 0.55;
                double oz = (i - 1.5) * pixStep * 1.15;
                Point2D.Double op = project3D(ox, organY, oz, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                Point2D.Double bp = project3D(oc.x, oc.y, oc.z, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                Color c = organColors[i];
                g2.setStroke(new BasicStroke(oc.activated ? 1.4f : 0.7f));
                g2.setColor(oc.activated ? c : new Color(c.getRed(), c.getGreen(), c.getBlue(), 120));
                g2.draw(new Line2D.Double(op, bp));
                int sz = Math.max(3, (int) (4.5 * scale));
                g2.fillOval((int) op.x - sz / 2, (int) op.y - sz / 2, sz, sz);
                g2.setColor(c);
                g2.drawString(organLabels[i], (int) op.x + sz / 2 + 2, (int) op.y + 3);
            }
        }

        private void drawSelectedBrainScaled(Graphics2D g2, Organism org, double centerX, double centerY,
                                             double cosY, double sinY, double cosP, double sinP, double scale) {
            for (Link link : org.links) {
                Cell from = org.cells[link.fromX][link.fromY][link.fromZ];
                Cell to = org.cells[link.toX][link.toY][link.toZ];
                Point2D.Double p1 = project3D(from.x, from.y, from.z, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                Point2D.Double p2 = project3D(to.x, to.y, to.z, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                if (link.activeSignal) {
                    g2.setStroke(new BasicStroke(1.5f));
                    g2.setColor(link.weight >= 0 ? new Color(0, 255, 190, 230) : new Color(255, 100, 100, 230));
                } else {
                    g2.setStroke(new BasicStroke(0.7f));
                    g2.setColor(link.weight >= 0 ? new Color(110, 180, 240, 100) : new Color(220, 120, 120, 90));
                }
                g2.draw(new Line2D.Double(p1, p2));
            }
            List<ProjectedCell> list = new ArrayList<>(org.n * org.n * org.n);
            double baseRadius = Math.max(2.0, (14.0 - org.n * 0.7) * scale);
            for (int ix = 0; ix < org.n; ix++) {
                for (int iy = 0; iy < org.n; iy++) {
                    for (int iz = 0; iz < org.n; iz++) {
                        Cell cell = org.cells[ix][iy][iz];
                        Point2D.Double p = project3D(cell.x, cell.y, cell.z, centerX, centerY, cosY, sinY, cosP, sinP, scale);
                        double depth = projectDepth(cell.x, cell.y, cell.z, cosY, sinY, cosP, sinP);
                        list.add(new ProjectedCell(cell, p.x, p.y, depth, baseRadius));
                    }
                }
            }
            list.sort(Comparator.comparingDouble(pc -> pc.depth));
            for (ProjectedCell pc : list) {
                drawSphere(g2, pc);
            }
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
                    2, new Color(195, 110, 255),
                    listOfNonNull(organism.moveCell, organism.moveRightCell),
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
                case MOVE_RIGHT:
                    mid = pc.cell.activated ? new Color(255, 110, 210) : new Color(175, 65, 145);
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

        public String getOverlayHeaderText() {
            int stepNow = environment != null ? environment.timeStep + 1 : 0;
            int stepMax = environment != null ? environment.maxTimeSteps : STEPS_PER_GEN;
            double eng = organism != null ? organism.energy : 0.0;
            double displayBest = (generation == 0 && organism != null) ? organism.fitness : bestFitness;
            return String.format("代数: %d  |  群体总数: %d  |  当前个体序号: %d  |  每轮时间: %.2fms  |  最优适应度: %.1f(#%d)  |  最差适应度: %.1f(#%d)  |  时间步: %d/%d  |  能量: %.1f  |  轴测投影",
                    generation, populationCount, organismIndex, roundMs,
                    displayBest, bestFitnessIndex, worstFitness, worstFitnessIndex,
                    stepNow, stepMax, eng);
        }

        private void drawOverlayLegend(Graphics2D g2) {
            g2.setFont(new Font("微软雅黑", Font.BOLD, 13));
            g2.setColor(Color.WHITE);
            g2.drawString(getOverlayHeaderText(), 16, 24);
            drawStepProgressBar(g2);

            g2.setFont(new Font("微软雅黑", Font.PLAIN, 11));
            g2.setColor(new Color(180, 200, 220));
            int lx = 16;
            int ly = 44;
            FontMetrics fm = g2.getFontMetrics();
            String prefix = "图例: ";
            g2.drawString(prefix, lx, ly);
            lx += fm.stringWidth(prefix);
            lx = drawLegendSphere(g2, fm, lx, ly, new Color(41, 128, 185), "视觉");
            lx = drawLegendSphere(g2, fm, lx, ly, new Color(39, 174, 96), "甜味");
            lx = drawLegendSphere(g2, fm, lx, ly, new Color(192, 57, 43), "痛觉");
            lx = drawLegendSphere(g2, fm, lx, ly, new Color(212, 172, 13), "进食");
            lx = drawLegendSphere(g2, fm, lx, ly, new Color(142, 68, 173), "运动");
            lx = drawLegendSphere(g2, fm, lx, ly, new Color(68, 92, 118), "脑细胞");
            g2.setColor(new Color(180, 200, 220));
            g2.drawString(" (滚轮缩放 / 左键拖拽旋转 / 中键拖拽平移)", lx, ly);
        }

        private int drawLegendSphere(Graphics2D g2, FontMetrics fm, int x, int baselineY, Color color, String label) {
            int d = 9;
            int cy = baselineY - d + 1;
            g2.setColor(color);
            g2.fillOval(x, cy, d, d);
            g2.setColor(color.brighter());
            g2.fillOval(x + 2, cy + 2, 3, 3);
            g2.setColor(new Color(180, 200, 220));
            int textX = x + d + 3;
            g2.drawString(label, textX, baselineY);
            return textX + fm.stringWidth(label) + 10;
        }

        private void drawStepProgressBar(Graphics2D g2) {
            int barX = 16;
            int barW = Math.max(120, getWidth() - 32);
            int barH = 14;
            int barY = Math.max(40, getHeight() - 24);
            int[] outcomes = (organism != null && organism.stepOutcomes != null) ? organism.stepOutcomes : null;
            int totalSteps = (outcomes != null && outcomes.length > 0) ? outcomes.length : STEPS_PER_GEN;
            int completedSteps = (organism != null) ? Math.max(0, Math.min(totalSteps, organism.getCurrentStep())) : 0;

            g2.setFont(new Font("微软雅黑", Font.PLAIN, 11));
            g2.setColor(new Color(200, 210, 225));
            String modeHint = singleStepObserveMode ? " [进入单步观察模式]" : "";
            g2.drawString(String.format("个体 #%d 步长行为进度 (%d/%d  绿:进食  蓝:避毒  红:错误)%s",
                            organismIndex, completedSteps, totalSteps, modeHint),
                    barX, barY - 4);

            // 指针位置之后的内容必须为空白色
            g2.setColor(Color.WHITE);
            g2.fillRect(barX, barY, barW, barH);
            if (outcomes != null && completedSteps > 0) {
                double segW = (double) barW / totalSteps;
                for (int s = 0; s < completedSteps; s++) {
                    int out = outcomes[s];
                    if (out == 1) {
                        g2.setColor(new Color(70, 210, 120));
                    } else if (out == 2) {
                        g2.setColor(new Color(70, 175, 240));
                    } else if (out == -1) {
                        g2.setColor(new Color(235, 85, 85));
                    } else {
                        g2.setColor(new Color(65, 70, 80));
                    }
                    int x1 = barX + (int) Math.round(s * segW);
                    int x2 = barX + (int) Math.round((s + 1) * segW);
                    g2.fillRect(x1, barY + 1, Math.max(1, x2 - x1), barH - 2);
                }
            }
            g2.setColor(new Color(120, 130, 145));
            g2.drawRect(barX, barY, barW, barH);

            // 绘制随时间步长移动的小指针
            int pointerX = barX + (int) Math.round((double) completedSteps / totalSteps * barW);
            pointerX = Math.max(barX, Math.min(barX + barW, pointerX));
            g2.setColor(new Color(255, 215, 0));
            g2.fillPolygon(
                    new int[] { pointerX, pointerX - 4, pointerX + 4 },
                    new int[] { barY, barY - 6, barY - 6 },
                    3);
            g2.drawLine(pointerX, barY, pointerX, barY + barH);
        }
    }

    public static class FitnessBarEntry {
        public final int index;
        public final boolean evaluated;
        public final double fitness;
        public final double eatGoodFitness;
        public final double avoidToxicFitness;
        public final double penaltyFitness;
        public final int lineageId;

        public FitnessBarEntry(int index, boolean evaluated, double fitness,
                               double eatGoodFitness, double avoidToxicFitness, double penaltyFitness) {
            this(index, evaluated, fitness, eatGoodFitness, avoidToxicFitness, penaltyFitness, -1);
        }

        public FitnessBarEntry(int index, boolean evaluated, double fitness,
                               double eatGoodFitness, double avoidToxicFitness, double penaltyFitness,
                               int lineageId) {
            this.index = index;
            this.evaluated = evaluated;
            this.fitness = fitness;
            this.eatGoodFitness = eatGoodFitness;
            this.avoidToxicFitness = avoidToxicFitness;
            this.penaltyFitness = penaltyFitness;
            this.lineageId = lineageId;
        }
    }

    public static class FitnessBarPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private List<FitnessBarEntry> entries = new ArrayList<>();
        private int selectedIndex = 1;
        private java.util.function.IntConsumer onDoubleClickSelect;

        FitnessBarPanel() {
            setBackground(new Color(18, 22, 32));
            setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, new Color(55, 65, 80)));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                            && !entries.isEmpty() && onDoubleClickSelect != null) {
                        int topY = 44;
                        int bottomMargin = 8;
                        double rowH = Math.max(4.0, (getHeight() - topY - bottomMargin) / (double) entries.size());
                        int row = (int) ((e.getY() - topY) / rowH);
                        if (row >= 0 && row < entries.size()) {
                            onDoubleClickSelect.accept(entries.get(row).index);
                        }
                    }
                }
            });
        }

        public void setOnDoubleClickSelect(java.util.function.IntConsumer onDoubleClickSelect) {
            this.onDoubleClickSelect = onDoubleClickSelect;
        }

        public void updateEntries(List<FitnessBarEntry> entries, int selectedIndex) {
            this.entries = entries != null ? new ArrayList<>(entries) : new ArrayList<>();
            this.selectedIndex = selectedIndex;
            repaint();
        }

        public void setSelectedIndex(int selectedIndex) {
            this.selectedIndex = selectedIndex;
            repaint();
        }

        public List<FitnessBarEntry> getEntriesForTest() {
            return new ArrayList<>(entries);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int count = entries.size();

            g2.setFont(new Font("微软雅黑", Font.BOLD, 12));
            g2.setColor(Color.WHITE);
            g2.drawString(String.format("群体适应度 (%d)", count), 10, 20);

            // 图例：进食 / 避开 / 扣分
            g2.setFont(new Font("微软雅黑", Font.PLAIN, 10));
            drawLegendItem(g2, 10, 28, new Color(76, 200, 110), "进食");
            drawLegendItem(g2, 62, 28, new Color(64, 185, 255), "避开");
            drawLegendItem(g2, 114, 28, new Color(235, 85, 85), "扣分");

            if (count == 0) {
                g2.dispose();
                return;
            }

            double maxPositive = 20.0;
            double maxPenalty = 12.0;
            for (FitnessBarEntry e : entries) {
                if (e.evaluated) {
                    if (e.fitness > maxPositive) {
                        maxPositive = e.fitness;
                    }
                    if (e.fitness < 0 && -e.fitness > maxPenalty) {
                        maxPenalty = -e.fitness;
                    }
                }
            }

            int topY = 44;
            int bottomMargin = 8;
            double rowH = Math.max(4.0, (h - topY - bottomMargin) / (double) count);
            int barH = Math.max(2, (int) Math.floor(rowH * 0.65));
            int swatchX = 5;
            int swatchW = Math.max(4, Math.min(7, barH));
            int labelX = 15;
            int valueX = 35;
            int trackX = 81;
            int trackW = Math.max(20, w - trackX - 10);

            Font idxFont = new Font("Consolas", Font.PLAIN, rowH >= 10 ? 10 : 8);
            g2.setFont(idxFont);

            for (int i = 0; i < count; i++) {
                FitnessBarEntry e = entries.get(i);
                int yTop = topY + (int) Math.round(i * rowH);
                int trackY = yTop + Math.max(0, ((int) Math.round(rowH) - barH) / 2);

                if (e.index == selectedIndex) {
                    g2.setColor(new Color(45, 60, 88));
                    g2.fillRect(2, yTop, w - 4, Math.max(3, (int) Math.round(rowH)));
                }

                g2.setColor(lineageColor(e.lineageId, e.index));
                g2.fillRect(swatchX, trackY, swatchW, Math.max(3, barH));

                g2.setColor(e.index == selectedIndex ? Color.YELLOW : new Color(175, 190, 210));
                g2.drawString(String.format("%2d", e.index), labelX, trackY + barH);

                String valText = formatFitnessText(e);
                g2.setColor(e.evaluated
                        ? (e.fitness >= 0 ? new Color(210, 230, 245) : new Color(240, 130, 130))
                        : new Color(110, 125, 150));
                g2.drawString(valText, valueX, trackY + barH);

                // 空横条轨道
                g2.setColor(new Color(32, 38, 52));
                g2.fillRect(trackX, trackY, trackW, barH);
                g2.setColor(new Color(55, 65, 85));
                g2.drawRect(trackX, trackY, trackW, barH);

                if (!e.evaluated) {
                    continue; // 当前轮尚未运行到的个体横条为空
                }

                if (e.fitness > 0.0) {
                    int totalW = Math.max(2, (int) Math.round(trackW * Math.min(1.0, e.fitness / maxPositive)));
                    double posSum = e.eatGoodFitness + e.avoidToxicFitness;
                    int eatW = posSum > 0.0 ? (int) Math.round(totalW * (e.eatGoodFitness / posSum)) : totalW;
                    eatW = Math.max(0, Math.min(totalW, eatW));
                    int avoidW = totalW - eatW;

                    if (eatW > 0) {
                        g2.setColor(new Color(76, 200, 110));
                        g2.fillRect(trackX, trackY, eatW, barH);
                    }
                    if (avoidW > 0) {
                        g2.setColor(new Color(64, 185, 255));
                        g2.fillRect(trackX + eatW, trackY, avoidW, barH);
                    }
                } else if (e.fitness < 0.0) {
                    int negW = Math.max(2, (int) Math.round((trackW * 0.5) * Math.min(1.0, (-e.fitness) / maxPenalty)));
                    g2.setColor(new Color(235, 85, 85));
                    g2.fillRect(trackX, trackY, negW, barH);
                } else {
                    g2.setColor(new Color(140, 150, 170));
                    g2.fillRect(trackX, trackY, 2, barH);
                }
            }

            g2.dispose();
        }

        public static String formatFitnessText(FitnessBarEntry e) {
            if (e == null || !e.evaluated) {
                return "   -- ";
            }
            return String.format("%6.1f", e.fitness);
        }

        private Color lineageColor(int lineageId, int fallbackIndex) {
            int id = lineageId >= 0 ? lineageId : Math.max(0, fallbackIndex - 1);
            float hue = (float) ((id * 0.618033988749895) % 1.0);
            return Color.getHSBColor(hue, 0.78f, 0.92f);
        }

        private void drawLegendItem(Graphics2D g2, int x, int y, Color color, String text) {
            g2.setColor(color);
            g2.fillRect(x, y, 8, 8);
            g2.setColor(new Color(195, 210, 225));
            g2.drawString(text, x + 11, y + 8);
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
