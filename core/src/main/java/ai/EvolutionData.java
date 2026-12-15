package ai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 演化状态与最优个体持久化读写工具。
 */
public class EvolutionData {
    public static final String DEFAULT_FILE = "evolution_data.dat";

    public int generation;
    public int dimension;
    public double bestFitness;
    public final List<CellRecord> cellRecords = new ArrayList<>();
    public final List<LinkRecord> linkRecords = new ArrayList<>();
    public final List<OrganismRecord> eliteRecords = new ArrayList<>();

    public static class OrganismRecord {
        public double fitness;
        public final List<CellRecord> cellRecords = new ArrayList<>();
        public final List<LinkRecord> linkRecords = new ArrayList<>();
    }

    public static class CellRecord {
        public final int ix;
        public final int iy;
        public final int iz;
        public final String roleName;
        public final double threshold;

        public CellRecord(int ix, int iy, int iz, String roleName, double threshold) {
            this.ix = ix;
            this.iy = iy;
            this.iz = iz;
            this.roleName = roleName;
            this.threshold = threshold;
        }
    }

    public static class LinkRecord {
        public final int fromX, fromY, fromZ;
        public final int toX, toY, toZ;
        public final double weight;

        public LinkRecord(int fromX, int fromY, int fromZ, int toX, int toY, int toZ, double weight) {
            this.fromX = fromX;
            this.fromY = fromY;
            this.fromZ = fromZ;
            this.toX = toX;
            this.toY = toY;
            this.toZ = toZ;
            this.weight = weight;
        }
    }

    public static void save(File file, EvolutionData data) throws IOException {
        try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            writer.write("GENERATION=" + data.generation);
            writer.newLine();
            writer.write("DIMENSION=" + data.dimension);
            writer.newLine();
            writer.write("BEST_FITNESS=" + data.bestFitness);
            writer.newLine();
            if (!data.eliteRecords.isEmpty()) {
                for (OrganismRecord org : data.eliteRecords) {
                    writer.write("ORGANISM_START=" + org.fitness);
                    writer.newLine();
                    for (CellRecord c : org.cellRecords) {
                        writer.write("CELL=" + c.ix + "," + c.iy + "," + c.iz + "," + c.roleName + "," + c.threshold);
                        writer.newLine();
                    }
                    for (LinkRecord l : org.linkRecords) {
                        writer.write("LINK=" + l.fromX + "," + l.fromY + "," + l.fromZ + ","
                                + l.toX + "," + l.toY + "," + l.toZ + "," + l.weight);
                        writer.newLine();
                    }
                    writer.write("ORGANISM_END");
                    writer.newLine();
                }
            } else {
                for (CellRecord c : data.cellRecords) {
                    writer.write("CELL=" + c.ix + "," + c.iy + "," + c.iz + "," + c.roleName + "," + c.threshold);
                    writer.newLine();
                }
                for (LinkRecord l : data.linkRecords) {
                    writer.write("LINK=" + l.fromX + "," + l.fromY + "," + l.fromZ + ","
                            + l.toX + "," + l.toY + "," + l.toZ + "," + l.weight);
                    writer.newLine();
                }
            }
        }
    }

    public static EvolutionData load(File file) throws IOException {
        if (!file.exists()) {
            return null;
        }
        EvolutionData data = new EvolutionData();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            OrganismRecord currentOrg = null;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (line.startsWith("GENERATION=")) {
                    data.generation = Integer.parseInt(line.substring("GENERATION=".length()));
                } else if (line.startsWith("DIMENSION=")) {
                    data.dimension = Integer.parseInt(line.substring("DIMENSION=".length()));
                } else if (line.startsWith("BEST_FITNESS=")) {
                    data.bestFitness = Double.parseDouble(line.substring("BEST_FITNESS=".length()));
                } else if (line.startsWith("ORGANISM_START=")) {
                    currentOrg = new OrganismRecord();
                    currentOrg.fitness = Double.parseDouble(line.substring("ORGANISM_START=".length()));
                } else if (line.equals("ORGANISM_END")) {
                    if (currentOrg != null) {
                        data.eliteRecords.add(currentOrg);
                        currentOrg = null;
                    }
                } else if (line.startsWith("CELL=")) {
                    String[] parts = line.substring("CELL=".length()).split(",");
                    if (parts.length == 5) {
                        CellRecord rec = new CellRecord(
                                Integer.parseInt(parts[0]),
                                Integer.parseInt(parts[1]),
                                Integer.parseInt(parts[2]),
                                parts[3],
                                Double.parseDouble(parts[4]));
                        if (currentOrg != null) {
                            currentOrg.cellRecords.add(rec);
                        } else {
                            data.cellRecords.add(rec);
                        }
                    }
                } else if (line.startsWith("LINK=")) {
                    String[] parts = line.substring("LINK=".length()).split(",");
                    if (parts.length == 7) {
                        LinkRecord lr = new LinkRecord(
                                Integer.parseInt(parts[0]),
                                Integer.parseInt(parts[1]),
                                Integer.parseInt(parts[2]),
                                Integer.parseInt(parts[3]),
                                Integer.parseInt(parts[4]),
                                Integer.parseInt(parts[5]),
                                Double.parseDouble(parts[6]));
                        if (currentOrg != null) {
                            currentOrg.linkRecords.add(lr);
                        } else {
                            data.linkRecords.add(lr);
                        }
                    }
                }
            }
            if (data.cellRecords.isEmpty() && !data.eliteRecords.isEmpty()) {
                data.cellRecords.addAll(data.eliteRecords.get(0).cellRecords);
                data.linkRecords.addAll(data.eliteRecords.get(0).linkRecords);
            }
        }
        return data.dimension >= 2 && data.dimension <= 9 ? data : null;
    }
}
