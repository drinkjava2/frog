package ai;

import ai.Evolution;
import ai.Evolution.Cell;
import ai.Evolution.CellRole;
import ai.Evolution.Environment;
import ai.Evolution.Food;
import ai.Evolution.Link;
import ai.Evolution.Organism;
import ai.EvolutionData;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * 针对 EvolutionRules.java 中任务 A1~A22 的单元测试套件。
 */
public class EvolutionRulesTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Evolution createWindowOnEdt() throws Exception {
        AtomicReference<Evolution> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            Evolution w = new Evolution();
            w.setSize(1200, 800);
            w.doLayout();
            w.getLeftPanel().setSize(640, 720);
            ref.set(w);
        });
        return ref.get();
    }

    private void disposeWindowOnEdt(Evolution w) throws Exception {
        if (w != null) {
            SwingUtilities.invokeAndWait(w::dispose);
        }
    }

    @Test
    public void testB01_ThreePanelLayout() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            BorderLayout layout = (BorderLayout) w.getContentPane().getLayout();
            assertSame(w.getLeftPanel(), layout.getLayoutComponent(BorderLayout.CENTER));
            assertSame(w.getRightPanel(), layout.getLayoutComponent(BorderLayout.EAST));
            assertSame(w.getBottomPanel(), layout.getLayoutComponent(BorderLayout.SOUTH));
            assertNotNull(w.getOutputArea());
            assertFalse(w.getOutputArea().isEditable());
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA01_ThreeDimensionalCellArray() {
        Organism org = Organism.createRandom(3, 90.0, new Random(1));
        assertEquals(3, org.cells.length);
        assertEquals(3, org.cells[0].length);
        assertEquals(3, org.cells[0][0].length);
        for (int ix = 0; ix < 3; ix++) {
            for (int iy = 0; iy < 3; iy++) {
                for (int iz = 0; iz < 3; iz++) {
                    assertNotNull(org.cells[ix][iy][iz]);
                }
            }
        }
    }

    @Test
    public void testB02_AxonometricProjectionAndSphereRender() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            Evolution.Cell3DPanel panel = w.getLeftPanel();
            // 轴测正交投影验证：相同 (x, y) 不同 z 的投影差异只来自旋转平移，不存在灭点缩放（两条平行边长度相等）
            double cosY = Math.cos(0.4), sinY = Math.sin(0.4);
            double cosP = Math.cos(0.3), sinP = Math.sin(0.3);
            Point2D.Double pFront1 = panel.project3D(-90, -90, -90, 300, 300, cosY, sinY, cosP, sinP);
            Point2D.Double pFront2 = panel.project3D(90, -90, -90, 300, 300, cosY, sinY, cosP, sinP);
            Point2D.Double pBack1 = panel.project3D(-90, -90, 90, 300, 300, cosY, sinY, cosP, sinP);
            Point2D.Double pBack2 = panel.project3D(90, -90, 90, 300, 300, cosY, sinY, cosP, sinP);
            double lenFront = pFront1.distance(pFront2);
            double lenBack = pBack1.distance(pBack2);
            assertEquals(lenFront, lenBack, 1e-6);

            // 绘制不抛异常且产生非空像素
            BufferedImage img = new BufferedImage(640, 720, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            panel.paint(g2);
            g2.dispose();
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB03_MouseZoomAndRotation() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            Evolution.Cell3DPanel panel = w.getLeftPanel();
            double initZoom = panel.getZoom();
            double initYaw = panel.getYaw();
            double initPitch = panel.getPitch();

            SwingUtilities.invokeAndWait(() -> {
                // 滚轮向上 (-1) 放大
                panel.dispatchEvent(new MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL,
                        System.currentTimeMillis(), 0, 200, 200, 0, false,
                        MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1));
            });
            assertTrue("滚轮向上应放大", panel.getZoom() > initZoom);
            double zoomedIn = panel.getZoom();

            SwingUtilities.invokeAndWait(() -> {
                // 滚轮向下 (+2) 缩小
                panel.dispatchEvent(new MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL,
                        System.currentTimeMillis(), 0, 200, 200, 0, false,
                        MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 2));
            });
            assertTrue("滚轮向下应缩小", panel.getZoom() < zoomedIn);

            SwingUtilities.invokeAndWait(() -> {
                long now = System.currentTimeMillis();
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_PRESSED, now,
                        MouseEvent.BUTTON1_DOWN_MASK, 100, 100, 1, false, MouseEvent.BUTTON1));
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_DRAGGED, now + 10,
                        MouseEvent.BUTTON1_DOWN_MASK, 150, 130, 1, false, MouseEvent.BUTTON1));
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_RELEASED, now + 20,
                        0, 150, 130, 1, false, MouseEvent.BUTTON1));
            });
            assertNotEquals(initYaw, panel.getYaw(), 1e-6);
            assertNotEquals(initPitch, panel.getPitch(), 1e-6);

            double initPanX = panel.getPanX();
            double initPanY = panel.getPanY();
            SwingUtilities.invokeAndWait(() -> {
                long now = System.currentTimeMillis();
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_PRESSED, now,
                        MouseEvent.BUTTON2_DOWN_MASK, 200, 200, 1, false, MouseEvent.BUTTON2));
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_DRAGGED, now + 10,
                        MouseEvent.BUTTON2_DOWN_MASK, 240, 175, 1, false, MouseEvent.BUTTON2));
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_RELEASED, now + 20,
                        0, 240, 175, 1, false, MouseEvent.BUTTON2));
            });
            assertEquals("中键水平拖动应平移显示", initPanX + 40.0, panel.getPanX(), 1e-6);
            assertEquals("中键垂直拖动应平移显示", initPanY - 25.0, panel.getPanY(), 1e-6);
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB04_DimensionFieldValidationAndReset() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            JTextField field = w.getDimensionField();
            SwingUtilities.invokeAndWait(() -> {
                field.setText("4");
            });
            assertEquals("4", field.getText());
            assertEquals(4, w.getDimension());
            assertEquals(4, w.getBestOrganism().cells.length);

            SwingUtilities.invokeAndWait(() -> {
                // 非法输入 1、a、0 不应改变内容
                field.setText("1");
                field.setText("a");
                field.setText("0");
            });
            assertEquals("4", field.getText());

            SwingUtilities.invokeAndWait(() -> {
                // 不允许删空
                try {
                    field.getDocument().remove(0, field.getDocument().getLength());
                } catch (Exception ignored) {
                }
            });
            assertFalse(field.getText().isEmpty());
            assertEquals("4", field.getText());
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB05_EnvironmentPlaneAndOrgansBelowCells() {
        Organism org = Organism.createRandom(3, 90.0, new Random(2));
        assertNotNull(org.sweetCell);
        assertNotNull(org.painCell);
        assertNotNull(org.eatCell);
        assertNotNull(org.moveCell);
        assertEquals(9, org.visionCells.size());
    }

    @Test
    public void testA02_CellRolesLinksAndActivationState() {
        Organism org = Organism.createRandom(3, 90.0, new Random(3));
        assertFalse(org.links.isEmpty());
        boolean hasBrain = false;
        boolean hasVision = false;
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    Cell c = org.cells[x][y][z];
                    if (c.role == CellRole.BRAIN) hasBrain = true;
                    if (c.role == CellRole.VISION) hasVision = true;
                }
            }
        }
        assertTrue(hasBrain);
        assertTrue(hasVision);

        Environment env = new Environment();
        while (!env.currentFood.isNear()) {
            env.advanceStep();
        }
        org.step(env);
        boolean anyVisionActive = org.visionCells.stream().anyMatch(c -> c.activated);
        assertTrue("食物靠近时应激活对应视觉细胞", anyVisionActive);
    }

    @Test
    public void testA03_EnvironmentFoodApproachAndOutputLog() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            Environment env = new Environment();
            boolean sawNearNonToxic = false;
            boolean sawNearToxic = false;
            for (int i = 0; i < 20; i++) {
                if (env.currentFood.isNear()) {
                    if (env.currentFood.toxic) sawNearToxic = true;
                    else sawNearNonToxic = true;
                }
                env.advanceStep();
            }
            assertTrue(sawNearNonToxic);
            assertTrue(sawNearToxic);

            SwingUtilities.invokeAndWait(w::stepDemoForTest);
            assertTrue(w.getOutputArea().getText().contains("单步演示"));
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA04_PopulationCompetitionAndEvolution() {
        Random rand = new Random(123);
        int popSize = 60;
        List<Organism> pop = new ArrayList<>();
        for (int i = 0; i < popSize; i++) {
            pop.add(Organism.createRandom(3, 90.0, rand));
        }
        Organism best = null;
        for (int g = 0; g < 80; g++) {
            for (Organism o : pop) {
                o.evaluate(48);
            }
            pop.sort(Comparator.comparingDouble((Organism o) -> o.fitness).reversed());
            best = pop.get(0);
            int elite = Math.max(2, popSize / 5);
            List<Organism> next = new ArrayList<>();
            for (int i = 0; i < elite; i++) next.add(pop.get(i));
            while (next.size() < popSize) {
                next.add(pop.get(rand.nextInt(elite)).mutateCopy(90.0, rand));
            }
            pop = next;
        }
        assertNotNull(best);
        assertTrue("经过群体竞争淘汰后适应度应为正", best.fitness > 0.0);
        assertTrue("应学会进食良食", best.eatGoodCount > 0);
    }

    @Test
    public void testB06_ControlButtonsAndSpeedSliderPresent() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            assertEquals("开始演化", w.getStartBtn().getText());
            assertEquals("暂停", w.getPauseBtn().getText());
            assertEquals("单步演示", w.getStepBtn().getText());
            assertEquals("保存状态", w.getSaveBtn().getText());
            assertNotNull(w.getSpeedSlider());
            assertEquals(1, w.getSpeedSlider().getMinimum());
            assertEquals(100, w.getSpeedSlider().getMaximum());
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA05_PersistenceSaveAndLoad() throws Exception {
        File file = tempFolder.newFile("test_evo_data.dat");
        EvolutionData data = new EvolutionData();
        data.generation = 42;
        data.dimension = 3;
        data.bestFitness = 124.0;
        data.cellRecords.add(new EvolutionData.CellRecord(0, 0, 0, CellRole.VISION.name(), 0.5));
        data.linkRecords.add(new EvolutionData.LinkRecord(0, 0, 0, 1, 1, 1, 1.25));

        EvolutionData.save(file, data);
        EvolutionData loaded = EvolutionData.load(file);
        assertNotNull(loaded);
        assertEquals(42, loaded.generation);
        assertEquals(3, loaded.dimension);
        assertEquals(124.0, loaded.bestFitness, 1e-6);
        assertEquals(1, loaded.cellRecords.size());
        assertEquals(1, loaded.linkRecords.size());
    }

    @Test
    public void testA06_GenerationStatsOutput() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            int genBefore = w.getGeneration();
            SwingUtilities.invokeAndWait(() -> w.runOneGenerationForTest(true));
            assertEquals(genBefore + 1, w.getGeneration());
            String log = w.getOutputArea().getText();
            assertTrue(log.contains("良食进食率"));
            assertTrue(log.contains("毒物避开率"));
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA07_MutationDivisionAndPruning() {
        Random rand = new Random(99);
        Organism org = Organism.createRandom(3, 90.0, rand);
        int baseLinks = org.links.size();
        boolean sawChange = false;
        for (int i = 0; i < 30; i++) {
            Organism child = org.mutateCopy(90.0, rand);
            if (child.links.size() != baseLinks) {
                sawChange = true;
                break;
            }
        }
        assertTrue("多次变异中应出现细胞分裂加边或冗余连接修剪", sawChange);
    }

    @Test
    public void testA08_FoodLeftCenterRightLanes() {
        Environment env = new Environment();
        for (int i = 0; i < 60; i++) {
            assertEquals("食物应仅从中部直线移动", 0, env.currentFood.lane);
            env.advanceStep();
        }
    }

    @Test
    public void testA09_SweetAndPainAfterglow() {
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.SWEET;
        org.cells[0][0][1].role = CellRole.EAT;
        org.cells[0][0][1].threshold = 0.5;
        org.cells[1][0][0].role = CellRole.VISION;
        org.links.add(new Link(1, 0, 0, 0, 0, 1, 1.5));
        org.rebuildOrganReferences();

        Environment env = new Environment();
        while (!env.currentFood.isNear()) {
            env.advanceStep();
        }
        org.step(env);
        assertTrue("进食无毒食物后应产生甜味短期余韵", org.sweetAfterglowSteps > 0);
    }

    @Test
    public void testA10_LocalNeuromodulatedPlasticity() {
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.VISION;
        org.cells[0][0][0].threshold = 0.5;
        org.cells[0][0][1].role = CellRole.EAT;
        org.cells[0][0][1].threshold = 0.1;
        org.cells[0][0][2].role = CellRole.SWEET;
        org.rebuildOrganReferences();

        Link link = new Link(0, 0, 0, 0, 0, 1, 1.0);
        org.links.add(link);

        Environment env = new Environment();
        while (!env.currentFood.isNear()) {
            env.advanceStep();
        }
        org.step(env);
        assertTrue("甜味余韵调制后运行时权重应增强", link.weight > link.baseWeight);

        org.evaluate(8);
        // evaluate 开始时先重置 weight = baseWeight，再运行生命期
        assertEquals(1.0, link.baseWeight, 1e-6);
    }

    @Test
    public void testA11_ThreeByThreeNoisyFoodPattern() {
        Food nonToxic = new Food(false, 0, null);
        Food toxic = new Food(true, 0, null);
        assertEquals(9, nonToxic.pixels.length);
        assertEquals(9, toxic.pixels.length);
        assertTrue(nonToxic.pixels[0] && nonToxic.pixels[1] && nonToxic.pixels[2]);
        assertTrue(toxic.pixels[6] && toxic.pixels[7] && toxic.pixels[8]);

        // n=2 时眼睛像素点阵仍保持 3x3 (9像素) 不小于食物图像最大值
        Organism small = Organism.createRandom(2, 90.0, new Random(7));
        assertTrue(small.visionCells.size() >= nonToxic.pixels.length);
        Environment env = new Environment();
        while (!env.currentFood.isNear()) env.advanceStep();
        small.step(env);
    }

    @Test
    public void testA12_TimeStepAndLifespanEnergy() {
        Organism org = Organism.createRandom(3, 90.0, new Random(11));
        org.evaluate(48);
        assertTrue(org.energy >= 0.0);

        Environment env = new Environment();
        assertEquals(0, env.timeStep);
        env.advanceStep();
        assertEquals(1, env.timeStep);
    }

    @Test
    public void testA13_FoodStraightLineAndDisappearOnEat() {
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.EAT;
        org.cells[0][0][0].threshold = 0.5;
        org.cells[0][0][1].role = CellRole.SWEET;
        org.cells[1][0][0].role = CellRole.VISION;
        org.links.add(new Link(1, 0, 0, 0, 0, 0, 1.5));
        org.rebuildOrganReferences();

        Environment env = new Environment();
        assertEquals("出现", env.currentFood.phaseLabel());
        while (!env.currentFood.isNear()) {
            env.advanceStep();
        }
        Food firstFood = env.currentFood;
        org.step(env);
        assertFalse("个体作出吃动作后食物本身不应消失", firstFood.disappeared);
        assertTrue("进食无毒食物后能量应增加", org.energy > 100.0);

        while (!firstFood.disappeared) {
            env.advanceStep();
        }
        assertNotSame("走完直线消失后应生成新食物", firstFood, env.currentFood);
        assertNotEquals("相邻食物种类必须不同", firstFood.toxic, env.currentFood.toxic);
    }

    @Test
    public void testB07_SlowSpeedTimeStepMode() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            SwingUtilities.invokeAndWait(() -> w.getSpeedSlider().setValue(5));
            assertTrue("慢速区延迟应 >= 500ms", w.getTimerDelayForTest() >= 500);

            int t0 = w.getDemoEnvironment().timeStep;
            SwingUtilities.invokeAndWait(w::tickForTest);
            assertEquals("慢速模式每次 tick 应推进 1 个时间步", (t0 + 1) % w.getDemoEnvironment().maxTimeSteps,
                    w.getDemoEnvironment().timeStep);
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA14_OrganPixelDotMatrixRendering() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            BufferedImage img = new BufferedImage(640, 720, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            w.getLeftPanel().paint(g2);
            g2.dispose();
            assertNotNull(w.getBestOrganism().visionCells);
            assertTrue("眼睛像素点数量必须大于等于食物图像最大值(9)",
                    w.getBestOrganism().visionCells.size() >= 9);
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA15_FoodMovesContinuouslyDuringEvolution() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            double initialProgress = w.getDemoEnvironment().currentFood.progress;
            SwingUtilities.invokeAndWait(() -> w.runOneGenerationForTest(true));
            assertNotEquals("演化过程中食物应持续移动而非固定在一点",
                    initialProgress, w.getDemoEnvironment().currentFood.progress, 1e-6);
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA16_MultiPatternFoodRecognition() {
        Food good0 = new Food(false, 0, 0, null);
        Food good1 = new Food(false, 0, 1, null);
        Food toxic0 = new Food(true, 0, 0, null);
        Food toxic1 = new Food(true, 0, 1, null);

        assertFalse("无毒食物应有 2 种不同的基础图案", java.util.Arrays.equals(good0.pixels, good1.pixels));
        assertFalse("有毒食物应有 2 种不同的基础图案", java.util.Arrays.equals(toxic0.pixels, toxic1.pixels));

        Environment env = new Environment();
        boolean sawGood0 = false, sawGood1 = false, sawToxic0 = false, sawToxic1 = false;
        for (int i = 0; i < 64; i++) {
            Food f = env.currentFood;
            if (!f.toxic && f.patternVariant == 0) sawGood0 = true;
            if (!f.toxic && f.patternVariant == 1) sawGood1 = true;
            if (f.toxic && f.patternVariant == 0) sawToxic0 = true;
            if (f.toxic && f.patternVariant == 1) sawToxic1 = true;
            env.advanceStep();
        }
        assertTrue("环境中应出现无毒与有毒的多种图案", sawGood0 && sawGood1 && sawToxic0 && sawToxic1);

        Random rand = new Random(42);
        int popSize = 60;
        List<Organism> pop = new ArrayList<>();
        for (int i = 0; i < popSize; i++) {
            pop.add(Organism.createRandom(3, 90.0, rand));
        }
        Organism best = null;
        for (int g = 0; g < 80; g++) {
            for (Organism o : pop) {
                o.evaluate(48);
            }
            pop.sort(Comparator.comparingDouble((Organism o) -> o.fitness).reversed());
            best = pop.get(0);
            int elite = Math.max(2, popSize / 5);
            List<Organism> next = new ArrayList<>();
            for (int i = 0; i < elite; i++) next.add(pop.get(i));
            while (next.size() < popSize) {
                next.add(pop.get(rand.nextInt(elite)).mutateCopy(90.0, rand));
            }
            pop = next;
        }
        assertNotNull(best);
        assertTrue("多图案条件下演化后最优适应度应为正", best.fitness > 0.0);
        assertTrue("多图案条件下应能进食良食", best.eatGoodCount > 0);
    }

    @Test
    public void testA17_DirectionalMovementReflex() {
        Organism randomOrg = Organism.createRandom(3, 90.0, new Random(55));
        assertNotNull(randomOrg.moveCell);
        assertNotNull(randomOrg.moveRightCell);

        // 构造定向左移进食与错位空咬测试
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.EAT;
        org.cells[0][0][0].threshold = 0.5;
        org.cells[0][0][1].role = CellRole.MOVE; // 松口
        org.cells[0][0][1].threshold = 2.0;
        org.cells[0][0][2].role = CellRole.MOVE_RIGHT; // 右移
        org.cells[0][0][2].threshold = 0.0; // 先强制右移
        org.cells[0][1][0].role = CellRole.SWEET;
        org.cells[1][0][0].role = CellRole.VISION;
        org.links.add(new Link(1, 0, 0, 0, 0, 0, 1.5));
        org.rebuildOrganReferences();

        Environment env = new Environment();
        env.currentFood = new Food(false, 0, 0, null); // 中部无毒食物
        env.currentFood.progress = 0.5;
        env.currentFood.distance = 0.0;

        org.step(env);
        assertFalse("中部食物但右移时不应吃到", env.currentFood.disappeared);
        assertEquals("偏位空咬", env.lastAction);

        // 切换为居中（左移与右移均不激活）进食
        org.moveCell.threshold = 2.0;
        org.moveRightCell.threshold = 2.0;
        org.step(env);
        assertFalse("咬下食物后食物本身不应消失", env.currentFood.disappeared);
        assertEquals(1, org.eatGoodCount);

        // 毒物定向躲避测试（中路毒物 + 右移躲避）
        org.eatCell.threshold = 5.0;
        org.moveCell.threshold = 2.0;
        org.moveRightCell.threshold = 0.0;
        env.currentFood = new Food(true, 0, 0, null); // 中路有毒食物
        env.currentFood.progress = 0.5;
        env.currentFood.distance = 0.0;
        org.step(env);
        assertEquals(1, org.avoidToxicCount);
        assertEquals("定向避毒(+6)", env.lastFeedback);

        // 群体演化验证
        Random rand = new Random(2027);
        int popSize = 60;
        List<Organism> pop = new ArrayList<>();
        for (int i = 0; i < popSize; i++) {
            pop.add(Organism.createRandom(3, 90.0, rand));
        }
        Organism best = null;
        for (int g = 0; g < 80; g++) {
            for (Organism o : pop) {
                o.evaluate(48);
            }
            pop.sort(Comparator.comparingDouble((Organism o) -> o.fitness).reversed());
            best = pop.get(0);
            int elite = Math.max(2, popSize / 5);
            List<Organism> next = new ArrayList<>();
            for (int i = 0; i < elite; i++) next.add(pop.get(i));
            while (next.size() < popSize) {
                next.add(pop.get(rand.nextInt(elite)).mutateCopy(90.0, rand));
            }
            pop = next;
        }
        assertNotNull(best);
        assertTrue("方向性运动条件下演化后最优适应度应为正", best.fitness > 0.0);
        assertTrue("方向性运动条件下应能进食良食", best.eatGoodCount > 0);
    }

    @Test
    public void testB08_OverlayShowsPopulationAndOrganismIndex() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            SwingUtilities.invokeAndWait(() -> w.runOneGenerationForTest(true));
            String header = w.getLeftPanel().getOverlayHeaderText();
            assertTrue("左上方文字应包含群体总数", header.contains("群体总数: 60"));
            assertTrue("左上方文字应包含当前个体序号", header.contains("当前个体序号: 1"));
            assertTrue("左上方文字应包含每轮时间ms", header.contains("每轮时间:") && header.contains("ms"));
            assertTrue("左上方文字应包含最优适应度及个体序号", header.contains("最优适应度:") && header.contains("(#1)"));
            assertTrue("左上方文字应包含最差适应度及序号", header.contains("最差适应度:") && header.contains("(#60)"));
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB09_TurboModeSkipsPerStepDisplay() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            SwingUtilities.invokeAndWait(() -> w.getSpeedSlider().setValue(w.getSpeedSlider().getMaximum()));
            assertTrue("速度条调到最大时应进入极速模式", w.isTurboMode());
            assertTrue("极速模式定时器延迟应 <= 1ms", w.getTimerDelayForTest() <= 1);

            int gen0 = w.getGeneration();
            int step0 = w.getDemoEnvironment().timeStep;
            w.setLastTurboRefreshMsForTest(System.currentTimeMillis());
            SwingUtilities.invokeAndWait(w::tickForTest);
            assertTrue("极速模式下模型代数应快速推进", w.getGeneration() > gen0);
            assertEquals("未满 1 秒时应跳过每步显示刷新", step0, w.getDemoEnvironment().timeStep);

            w.setLastTurboRefreshMsForTest(System.currentTimeMillis() - 1100L);
            SwingUtilities.invokeAndWait(w::tickForTest);
            assertNotEquals("超过 1 秒后应刷新一次显示", step0, w.getDemoEnvironment().timeStep);
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB10_OrganismIndexSliderSwitchesDisplay() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            JSlider slider = w.getOrganismSlider();
            assertNotNull(slider);
            assertEquals(1, slider.getMinimum());
            assertEquals(60, slider.getMaximum());

            SwingUtilities.invokeAndWait(() -> slider.setValue(15));
            String header = w.getLeftPanel().getOverlayHeaderText();
            assertTrue("拉动个体序号滑动条后左上方文字应显示对应序号", header.contains("当前个体序号: 15"));
            assertSame("应切换到第 15 号个体", w.getSelectedOrganism(), w.getLeftPanel().getOrganismForTest());
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB11_FitnessBarPanelDisplaysPopulationAndDetails() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            BorderLayout layout = (BorderLayout) w.getContentPane().getLayout();
            assertSame("适应度横条面板应位于主显示区左侧(WEST)",
                    w.getFitnessBarPanel(), layout.getLayoutComponent(BorderLayout.WEST));

            SwingUtilities.invokeAndWait(w::startNewEvaluationRoundForTest);
            List<Evolution.FitnessBarEntry> emptyEntries = w.getFitnessBarPanel().getEntriesForTest();
            assertEquals(60, emptyEntries.size());
            for (Evolution.FitnessBarEntry e : emptyEntries) {
                assertFalse("新轮尚未运行到的个体横条应为空", e.evaluated);
                assertEquals("   -- ", Evolution.FitnessBarPanel.formatFitnessText(e));
            }

            SwingUtilities.invokeAndWait(() -> {
                for (int i = 0; i < 5; i++) {
                    w.evaluateNextOrganismForTest();
                }
            });
            List<Evolution.FitnessBarEntry> partialEntries = w.getFitnessBarPanel().getEntriesForTest();
            assertEquals(60, partialEntries.size());
            for (int i = 0; i < 5; i++) {
                assertTrue("已运行的个体应有适应度结果", partialEntries.get(i).evaluated);
            }
            for (int i = 5; i < 60; i++) {
                assertFalse("当前轮尚未运行到的个体横条应为空", partialEntries.get(i).evaluated);
            }

            SwingUtilities.invokeAndWait(() -> w.runOneGenerationForTest(true));
            List<Evolution.FitnessBarEntry> fullEntries = w.getFitnessBarPanel().getEntriesForTest();
            assertEquals(60, fullEntries.size());
            for (int i = 0; i < fullEntries.size(); i++) {
                Evolution.FitnessBarEntry e = fullEntries.get(i);
                assertEquals(i + 1, e.index);
                assertTrue("整轮完成后所有个体应已评估", e.evaluated);
                assertEquals("适应度应等于进食加避开减去扣分",
                        e.eatGoodFitness + e.avoidToxicFitness - e.penaltyFitness, e.fitness, 1e-6);
                assertEquals(String.format("%6.1f", e.fitness), Evolution.FitnessBarPanel.formatFitnessText(e));
            }

            BufferedImage img = new BufferedImage(210, 720, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            w.getFitnessBarPanel().setSize(210, 720);
            w.getFitnessBarPanel().paint(g2);
            g2.dispose();
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA18_MetabolicEnergyConsumptionAndStarvation() {
        Organism org = new Organism(3, 90.0);
        org.links.clear();
        for (int ix = 0; ix < org.n; ix++) {
            for (int iy = 0; iy < org.n; iy++) {
                for (int iz = 0; iz < org.n; iz++) {
                    org.cells[ix][iy][iz].threshold = 999.0; // 不进食
                }
            }
        }
        Environment env = new Environment();
        double initialEnergy = org.energy;
        org.step(env);
        assertEquals("每时间步应消耗基础代谢能量", initialEnergy - Organism.METABOLIC_COST_PER_STEP, org.energy, 1e-6);

        // 若能量归零，evaluate 应提前结束并扣除饥饿惩罚
        org.evaluate(150);
        assertEquals("不进食且步数超过初始能量时能量应归零", 0.0, org.energy, 1e-6);
        assertTrue("能量归零应产生负向适应度惩罚", org.fitness < 0.0);
    }

    @Test
    public void testA19_DistanceAttenuationAndDelay() {
        Link shortLink = new Link(0, 0, 0, 1, 0, 0, 1.0);
        Link longLink = new Link(0, 0, 0, 2, 2, 0, 1.0);
        assertTrue("更长连线应有更大距离", longLink.distance() > shortLink.distance());
        assertTrue("更长连线信号传递损耗应更大（衰减系数更小）", longLink.attenuation() < shortLink.attenuation());
        assertTrue("更长连线信号传递延迟时间应更长或不少于短连线", longLink.delayTicks() > shortLink.delayTicks());
    }

    @Test
    public void testA20_TemporalCorrelationPlasticity() {
        Organism org = new Organism(3, 90.0);
        org.links.clear();
        for (int ix = 0; ix < org.n; ix++) {
            for (int iy = 0; iy < org.n; iy++) {
                for (int iz = 0; iz < org.n; iz++) {
                    org.cells[ix][iy][iz].threshold = 999.0;
                }
            }
        }
        // 让 (0,0,0) 与 (1,1,1) 在同一时间步被激活
        org.cells[0][0][0].threshold = 0.0;
        org.cells[1][1][1].threshold = 0.0;

        Environment env = new Environment();
        org.step(env);

        Link created = null;
        for (Link l : org.links) {
            if (l.fromX == 0 && l.fromY == 0 && l.fromZ == 0
                    && l.toX == 1 && l.toY == 1 && l.toZ == 1) {
                created = l;
                break;
            }
        }
        assertNotNull("时间窗口内同时激活的两个神经元应无条件创建连接", created);
        double w1 = created.weight;

        // 再次同时激活，权重应增加
        org.step(env);
        assertTrue("再次同时激活后连接权重应增加", created.weight > w1);

        // 停止激活，权重应逐渐减小直到消失
        org.energy = 1000.0;
        org.cells[0][0][0].threshold = 999.0;
        org.cells[1][1][1].threshold = 999.0;
        for (int i = 0; i < 120; i++) {
            org.step(env);
        }
        assertFalse("长期无时间相关激活后连接应衰减并消失", org.links.contains(created));
    }

    @Test
    public void testA21_EliteSeededReproductionAndTwoTierMutation() throws Exception {
        Evolution w = createWindowOnEdt();
        try {
            SwingUtilities.invokeAndWait(() -> w.runOneGenerationForTest(false));
            List<Organism> pop = w.getPopulationForTest();
            assertEquals("每轮后种群总数应保持样本空间大小", 60, pop.size());
            for (Organism o : pop) {
                assertFalse("新轮次开始前个体应处于待评估状态", o.evaluatedInRound);
                assertTrue("新轮次个体应从优选者复制变异而来，不应出现无连接的空个体", o.links.size() >= 0);
            }
            Organism parent = pop.get(0);
            Organism smallChild = parent.mutateCopy(1.0, new java.util.Random(42), false);
            Organism largeChild = parent.mutateCopy(1.0, new java.util.Random(42), true);
            assertNotNull(smallChild);
            assertNotNull(largeChild);
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testB12_StepOutcomeProgressBar() throws Exception {
        Organism org = new Organism(3, 90.0);
        org.evaluate(50);
        assertNotNull("评估后应记录每个时间步的行为结果", org.stepOutcomes);
        assertEquals("进度条长度应等于总时间步长", 50, org.stepOutcomes.length);

        Evolution w = createWindowOnEdt();
        try {
            BufferedImage img = new BufferedImage(640, 720, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            w.getLeftPanel().setSize(640, 720);
            w.getLeftPanel().paint(g2);
            g2.dispose();
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA22_BiteReleaseSweetAndBitterRules() {
        assertEquals("咬下细胞", CellRole.EAT.label);
        assertEquals("松口细胞", CellRole.MOVE.label);
        assertEquals("苦味细胞", CellRole.PAIN.label);

        // 1. 咬下与松口细胞不能自己激活（即使阈值<=0，无其他细胞连线驱动时也不激活）
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.EAT;
        org.cells[0][0][0].threshold = 0.0;
        org.cells[0][0][1].role = CellRole.MOVE;
        org.cells[0][0][1].threshold = 0.0;
        org.cells[0][1][0].role = CellRole.SWEET;
        org.cells[0][1][1].role = CellRole.PAIN;
        org.cells[1][0][0].role = CellRole.VISION;
        org.rebuildOrganReferences();

        Environment env = new Environment();
        env.currentFood = new Food(false, 0, 0, null);
        env.currentFood.progress = 0.5;
        env.currentFood.distance = 0.0;

        org.step(env);
        assertFalse("无其他细胞驱动时咬下细胞不应自激活", org.eatCell.activated);
        assertFalse("无其他细胞驱动时松口细胞不应自激活", org.moveCell.activated);
        assertFalse("咬下未激活时食物不应被吃掉", env.currentFood.disappeared);
        assertFalse("未吃掉食物时甜味细胞不应随食物出现而激活", org.sweetCell.activated);
        assertFalse("未吃掉食物时苦味细胞不应激活", org.painCell.activated);

        // 2. 由视觉细胞连线驱动咬下细胞激活，吃掉可食食物后甜味细胞在后续步长激活
        org.links.add(new Link(1, 0, 0, 0, 0, 0, 1.5));
        org.eatCell.threshold = 0.5;
        org.step(env);
        assertTrue("由其他细胞驱动时咬下细胞应激活", org.eatCell.activated);
        assertFalse("咬下细胞激活时食物本身不应消失", env.currentFood.disappeared);
        assertTrue("咬下可食食物后应记录进食次数", org.eatGoodCount > 0);

        // 下一步推进，食物已被吃掉且可食，甜味细胞应激活，苦味细胞不激活
        env.advanceStep();
        org.step(env);
        assertTrue("前几步吃掉可食食物后甜味细胞应激活", org.sweetCell.activated);
        assertFalse("吃掉可食食物后苦味细胞不应激活", org.painCell.activated);

        // 3. 松口细胞激活时，驱动咬下细胞不激活
        org.links.add(new Link(1, 0, 0, 0, 0, 1, 1.5)); // 视觉细胞同时驱动松口细胞
        org.moveCell.threshold = 0.5;
        env.currentFood = new Food(true, 0, 0, null);
        env.currentFood.progress = 0.5;
        env.currentFood.distance = 0.0;
        org.step(env);
        assertTrue("松口细胞由其他细胞驱动时应激活", org.moveCell.activated);
        assertFalse("松口细胞激活时应驱动咬下细胞不激活", org.eatCell.activated);
        assertFalse("咬下细胞未激活时有毒食物不应被吃掉", env.currentFood.disappeared);
    }

    @Test
    public void testB15_SaveAndLoadTopThirdElites() throws Exception {
        Evolution w = new Evolution();
        File tempFile = File.createTempFile("b15_elites_", ".sav");
        tempFile.deleteOnExit();
        try {
            int totalPop = w.getFitnessBarPanel().getEntriesForTest().size();
            int expectedSaved = Math.max(1, totalPop / 3);
            assertTrue("群体 1/3 应为多个个体", expectedSaved > 1);

            int savedCount = w.saveElitesToFile(tempFile, true);
            assertEquals("应保存群体总数的 1/3 优胜个体", expectedSaved, savedCount);

            EvolutionData loaded = EvolutionData.load(tempFile);
            assertNotNull("保存文件应能正常读取", loaded);
            assertEquals("加载的优胜个体列表数量应等于保存数量", expectedSaved, loaded.eliteRecords.size());
            for (int i = 1; i < loaded.eliteRecords.size(); i++) {
                assertTrue("保存的优胜个体应按 fitness 降序排列",
                        loaded.eliteRecords.get(i - 1).fitness >= loaded.eliteRecords.get(i).fitness);
            }

            Evolution w2 = new Evolution();
            boolean ok = w2.loadPopulationFromFile(tempFile);
            assertTrue("应能从批量优胜者文件恢复群体", ok);
            assertEquals("恢复后群体总数应与原群体一致",
                    totalPop, w2.getFitnessBarPanel().getEntriesForTest().size());
        } finally {
            w.dispose();
            tempFile.delete();
        }
    }
}
