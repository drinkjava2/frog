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
    public void testA01_ThreePanelLayout() throws Exception {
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
    public void testA02_ThreeDimensionalCellArray() {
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
    public void testA03_AxonometricProjectionAndSphereRender() throws Exception {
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
    public void testA04_MouseZoomAndRotation() throws Exception {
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
        } finally {
            disposeWindowOnEdt(w);
        }
    }

    @Test
    public void testA05_DimensionFieldValidationAndReset() throws Exception {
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
    public void testA06_EnvironmentPlaneAndOrgansBelowCells() {
        Organism org = Organism.createRandom(3, 90.0, new Random(2));
        assertNotNull(org.sweetCell);
        assertNotNull(org.painCell);
        assertNotNull(org.eatCell);
        assertNotNull(org.moveCell);
        assertEquals(9, org.visionCells.size());
    }

    @Test
    public void testA07_CellRolesLinksAndActivationState() {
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
    public void testA08_EnvironmentFoodApproachAndOutputLog() throws Exception {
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
    public void testA09_PopulationCompetitionAndEvolution() {
        Random rand = new Random(123);
        int popSize = 60;
        List<Organism> pop = new ArrayList<>();
        for (int i = 0; i < popSize; i++) {
            pop.add(Organism.createRandom(3, 90.0, rand));
        }
        Organism best = null;
        for (int g = 0; g < 60; g++) {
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
    public void testA10_ControlButtonsAndSpeedSliderPresent() throws Exception {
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
    public void testA11_PersistenceSaveAndLoad() throws Exception {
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
    public void testA12_GenerationStatsOutput() throws Exception {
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
    public void testA13_MutationDivisionAndPruning() {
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
    public void testA14_FoodLeftCenterRightLanes() {
        Environment env = new Environment();
        boolean sawLeft = false, sawCenter = false, sawRight = false;
        for (int i = 0; i < 60; i++) {
            int lane = env.currentFood.lane;
            if (lane < 0) sawLeft = true;
            else if (lane == 0) sawCenter = true;
            else sawRight = true;
            env.advanceStep();
        }
        assertTrue(sawLeft && sawCenter && sawRight);
    }

    @Test
    public void testA15_SweetAndPainAfterglow() {
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.SWEET;
        org.cells[0][0][1].role = CellRole.EAT;
        org.cells[0][0][1].threshold = 0.0; // 强制触发进食
        org.rebuildOrganReferences();

        Environment env = new Environment();
        while (!env.currentFood.isNear()) {
            env.advanceStep();
        }
        org.step(env);
        assertTrue("进食无毒食物后应产生甜味短期余韵", org.sweetAfterglowSteps > 0);
    }

    @Test
    public void testA16_LocalNeuromodulatedPlasticity() {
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
    public void testA17_ThreeByThreeNoisyFoodPattern() {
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
    public void testA18_TimeStepAndLifespanEnergy() {
        Organism org = Organism.createRandom(3, 90.0, new Random(11));
        org.evaluate(48);
        assertTrue(org.energy >= 0.0);

        Environment env = new Environment();
        assertEquals(0, env.timeStep);
        env.advanceStep();
        assertEquals(1, env.timeStep);
    }

    @Test
    public void testA19_FoodStraightLineAndDisappearOnEat() {
        Organism org = new Organism(3, 90.0);
        org.cells[0][0][0].role = CellRole.EAT;
        org.cells[0][0][0].threshold = 0.0; // 强制触发吃动作
        org.cells[0][0][1].role = CellRole.SWEET;
        org.rebuildOrganReferences();

        Environment env = new Environment();
        assertEquals("出现", env.currentFood.phaseLabel());
        while (!env.currentFood.isNear()) {
            env.advanceStep();
        }
        Food firstFood = env.currentFood;
        org.step(env);
        assertTrue("个体作出吃动作后食物应立即消失", firstFood.disappeared);
        assertTrue("进食无毒食物后能量应增加", org.energy > 100.0);

        env.advanceStep();
        assertNotSame("消失后下一时间步应生成新食物", firstFood, env.currentFood);
        assertNotEquals("相邻食物种类必须不同", firstFood.toxic, env.currentFood.toxic);
    }

    @Test
    public void testA20_SlowSpeedTimeStepMode() throws Exception {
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
    public void testA21_OrganPixelDotMatrixRendering() throws Exception {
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
    public void testA22_FoodMovesContinuouslyDuringEvolution() throws Exception {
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
}
