import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public class Main {
    private static final int SCENE_WIDTH = 350;
    private static final int SCENE_HEIGHT = 175;
    private static final int GROUND_Y = 123;
    private static final int PLAYER_X = 77;
    private static final int CHUNK_WIDTH = 220;

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--self-test")) {
            runSelfTest();
            return;
        }
        SwingUtilities.invokeLater(GameWindow::new);
    }

    private static final class GameWindow extends JFrame {
        private GameWindow() {
            super("Taskbar Runner");
            setUndecorated(true);
            setAlwaysOnTop(true);
            setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

            GamePanel panel = new GamePanel();
            setContentPane(panel);

            GraphicsDevice device = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
                setBackground(new Color(0, 0, 0, 0));
            } else {
                setBackground(new Color(35, 91, 112));
            }

            Rectangle workArea = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            int width = Math.min(SCENE_WIDTH, workArea.width);
            int height = Math.min(SCENE_HEIGHT, workArea.height);
            int x = workArea.x + workArea.width - width;
            setBounds(x, workArea.y + workArea.height - height, width, height);
            setVisible(true);
            panel.requestFocusInWindow();
        }
    }

    private static final class GamePanel extends JPanel {
        private final GameState game = new GameState();
        private final GameAssets assets = GameAssets.load();
        private final Timer timer;
        private long previousTick = System.nanoTime();

        private GamePanel() {
            setOpaque(false);
            setFocusable(true);
            installKeys();
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    double scale = getWidth() / (double) SCENE_WIDTH;
                    int x = (int) (event.getX() / scale);
                    int y = (int) (event.getY() / (getHeight() / (double) SCENE_HEIGHT));
                    if (y >= 32 && y < 55 && x >= SCENE_WIDTH - 27) {
                        System.exit(0);
                    } else if (y >= 32 && y < 55 && x >= SCENE_WIDTH - 53) {
                        game.paused = !game.paused;
                    } else if (y >= 32 && y < 55 && x >= SCENE_WIDTH - 79) {
                        Window window = SwingUtilities.getWindowAncestor(GamePanel.this);
                        if (window instanceof JFrame frame) {
                            frame.setState(JFrame.ICONIFIED);
                        }
                    }
                }
            });
            timer = new Timer(16, this::tick);
            timer.start();
        }

        private void installKeys() {
            InputMap input = getInputMap(WHEN_IN_FOCUSED_WINDOW);
            ActionMap actions = getActionMap();
            input.put(KeyStroke.getKeyStroke("SPACE"), "toggle-pause");
            actions.put("toggle-pause", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    game.paused = !game.paused;
                }
            });
            input.put(KeyStroke.getKeyStroke("ESCAPE"), "exit-game");
            actions.put("exit-game", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    System.exit(0);
                }
            });

            bindMovement(input, actions, "LEFT", -1);
            bindMovement(input, actions, "A", -1);
            bindMovement(input, actions, "RIGHT", 1);
            bindMovement(input, actions, "D", 1);
            bindAction(input, actions, "pressed UP", "jump-up", game::jump);
            bindAction(input, actions, "pressed W", "jump-w", game::jump);
            bindAction(input, actions, "pressed J", "manual-attack-j", game::manualAttack);
            bindAction(input, actions, "pressed X", "manual-attack-x", game::manualAttack);
        }

        private void bindMovement(InputMap input, ActionMap actions, String key, int direction) {
            bindAction(input, actions, "pressed " + key, "move-" + key, () -> game.setMovement(direction, true));
            bindAction(input, actions, "released " + key, "stop-" + key, () -> game.setMovement(direction, false));
        }

        private void bindAction(InputMap input, ActionMap actions, String keyStroke, String name, Runnable callback) {
            input.put(KeyStroke.getKeyStroke(keyStroke), name);
            actions.put(name, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    callback.run();
                }
            });
        }

        private void tick(ActionEvent event) {
            long now = System.nanoTime();
            double elapsed = Math.min((now - previousTick) / 1_000_000_000.0, 0.05);
            previousTick = now;
            game.update(elapsed);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.scale(getWidth() / (double) SCENE_WIDTH, getHeight() / (double) SCENE_HEIGHT);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            drawWorld(g, game, assets);
            drawEntities(g, game, assets);
            drawRunner(g, game, assets);
            drawHud(g, game, assets);
            g.dispose();
        }
    }

    private static final class GameState {
        private final Map<Integer, Entity> entities = new HashMap<>();
        private double distance;
        private double runTime;
        private double speedBoostTime;
        private double weaponBoostTime;
        private double attackTimer;
        private double attackAnimationTime;
        private double jumpHeight;
        private double jumpVelocity;
        private double manualTime;
        private double playerOffset;
        private int generatedThroughChunk = -1;
        private int coins;
        private int experience;
        private int movementDirection;
        private boolean paused;

        private void update(double elapsed) {
            if (paused) {
                return;
            }
            runTime += elapsed;
            speedBoostTime = Math.max(0, speedBoostTime - elapsed);
            weaponBoostTime = Math.max(0, weaponBoostTime - elapsed);
            manualTime = Math.max(0, manualTime - elapsed);
            attackTimer = Math.max(0, attackTimer - elapsed);
            attackAnimationTime = Math.max(0, attackAnimationTime - elapsed);
            distance += elapsed * (speedBoostTime > 0 ? 72 : 54);
            if (movementDirection != 0) {
                manualTime = Math.max(manualTime, 0.15);
                playerOffset = Math.max(-35, Math.min(205, playerOffset + movementDirection * elapsed * 88));
            }
            if (jumpHeight > 0 || jumpVelocity > 0) {
                jumpHeight += jumpVelocity * elapsed;
                jumpVelocity -= 570 * elapsed;
                if (jumpHeight <= 0) {
                    jumpHeight = 0;
                    jumpVelocity = 0;
                }
            }
            ensureEntities();
            collectItems();
            if (!manualMode()) {
                attackMobs();
            }
            entities.values().removeIf(entity -> entity.x < playerPosition() - 100);
        }

        private void setMovement(int direction, boolean pressed) {
            if (pressed) {
                movementDirection = direction;
                manualTime = 3;
            } else if (movementDirection == direction) {
                movementDirection = 0;
                manualTime = 3;
            }
        }

        private void jump() {
            manualTime = 3;
            if (jumpHeight == 0) {
                jumpVelocity = 230;
            }
        }

        private void manualAttack() {
            manualTime = 3;
            if (attackTimer > 0) {
                return;
            }
            beginAttack();
            Entity target = null;
            double nearestDistance = Double.MAX_VALUE;
            for (Entity entity : entities.values()) {
                double relativeX = entity.x - playerPosition();
                if (entity.kind == EntityKind.MOB && !entity.defeated && relativeX >= -4 && relativeX <= 58 && relativeX < nearestDistance) {
                    target = entity;
                    nearestDistance = relativeX;
                }
            }
            if (target != null) {
                damageMob(target);
            }
        }

        private void ensureEntities() {
            int lastChunk = (int) ((distance + SCENE_WIDTH) / CHUNK_WIDTH) + 2;
            for (int chunk = generatedThroughChunk + 1; chunk <= lastChunk; chunk++) {
                generatedThroughChunk = chunk;
                int id = chunk * 10;
                Random random = new Random(0x5EEDL + chunk * 7919L);
                double x = chunk * (double) CHUNK_WIDTH + 65 + random.nextInt(115);
                EntityKind kind = switch (Math.floorMod(chunk, 5)) {
                    case 0 -> EntityKind.MOB;
                    case 1 -> EntityKind.COIN;
                    case 2 -> EntityKind.XP;
                    case 3 -> EntityKind.POTION;
                    default -> EntityKind.SWORD;
                };
                entities.put(id, new Entity(id, x, kind, random.nextBoolean()));
                if (chunk % 3 == 0) {
                    for (int coin = 1; coin <= 3; coin++) {
                        entities.put(id + coin, new Entity(id + coin, x + coin * 24, EntityKind.COIN));
                    }
                }
            }
        }

        private void collectItems() {
            for (Entity entity : entities.values()) {
                if (entity.collected || entity.defeated || Math.abs(entity.x - playerPosition()) > 18) {
                    continue;
                }
                if (entity.kind == EntityKind.MOB) {
                    continue;
                }
                entity.collected = true;
                switch (entity.kind) {
                    case COIN -> coins++;
                    case XP -> experience += 25;
                    case POTION -> {
                        speedBoostTime = 8;
                        experience += 5;
                    }
                    case SWORD -> {
                        weaponBoostTime = 10;
                        coins += 2;
                    }
                    default -> {
                    }
                }
            }
        }

        private void attackMobs() {
            if (attackTimer > 0 || manualTime > 0) {
                return;
            }
            for (Entity entity : entities.values()) {
                if (entity.kind != EntityKind.MOB || entity.defeated || Math.abs(entity.x - playerPosition()) > 43) {
                    continue;
                }
                beginAttack();
                damageMob(entity);
                return;
            }
        }

        private void beginAttack() {
            attackTimer = 0.55;
            attackAnimationTime = 0.42;
        }

        private void damageMob(Entity entity) {
            entity.health -= weaponBoostTime > 0 ? 2 : 1;
            if (entity.health <= 0) {
                entity.defeated = true;
                entity.defeatedAt = runTime;
                coins += 5;
                experience += 20;
            }
        }

        private double playerPosition() {
            return distance + playerOffset;
        }

        private boolean manualMode() {
            return movementDirection != 0 || manualTime > 0;
        }

        private boolean hasPowerup() {
            return speedBoostTime > 0 || weaponBoostTime > 0;
        }

        private int level() {
            return 1 + experience / 100;
        }

        private int stage() {
            return 1 + (int) (distance / 1000);
        }
    }

    private enum EntityKind {
        COIN, XP, POTION, SWORD, MOB
    }

    private static final class Entity {
        private final int id;
        private final double x;
        private final EntityKind kind;
        private final boolean goblin;
        private int health = 2;
        private boolean collected;
        private boolean defeated;
        private double defeatedAt;

        private Entity(int id, double x, EntityKind kind) {
            this(id, x, kind, false);
        }

        private Entity(int id, double x, EntityKind kind, boolean goblin) {
            this.id = id;
            this.x = x;
            this.kind = kind;
            this.goblin = goblin;
        }
    }

    private static void drawWorld(Graphics2D g, GameState game, GameAssets assets) {
        if (game.stage() % 3 == 0) {
            g.drawImage(assets.cave, 0, 0, SCENE_WIDTH, GROUND_Y + 20, null);
        } else {
            g.setPaint(new java.awt.GradientPaint(0, 0, new Color(93, 185, 218), 0, GROUND_Y, new Color(194, 231, 211)));
            g.fillRect(0, 0, SCENE_WIDTH, SCENE_HEIGHT);
            for (int i = 0; i < 5; i++) {
                int x = (int) ((i * 235 - game.distance * 0.12) % (SCENE_WIDTH + 100)) - 40;
                g.setColor(new Color(255, 255, 255, 110));
                g.fillRect(x, 24 + i % 2 * 15, 34, 8);
                g.fillRect(x + 8, 18 + i % 2 * 15, 19, 8);
            }
            drawHills(g, game.distance * 0.12, 89, 46, new Color(136, 194, 105));
            drawHills(g, game.distance * 0.24, 105, 28, new Color(94, 157, 89));
            drawTrees(g, game.distance);
        }

        int tileWidth = assets.ground.getWidth();
        int scroll = (int) Math.floorMod((long) (game.distance * 0.9), tileWidth);
        for (int x = -scroll; x < SCENE_WIDTH; x += tileWidth) {
            g.drawImage(assets.ground, x, GROUND_Y, null);
        }

        g.setColor(new Color(35, 46, 55));
        g.setStroke(new BasicStroke(2));
        g.drawRect(1, 1, SCENE_WIDTH - 3, SCENE_HEIGHT - 3);
    }

    private static void drawHills(Graphics2D g, double offset, int baseline, int amplitude, Color color) {
        Path2D hill = new Path2D.Double();
        hill.moveTo(0, baseline);
        for (int x = 0; x <= SCENE_WIDTH; x += 8) {
            double worldX = x + offset;
            double y = baseline - Math.sin(worldX / 115.0) * amplitude
                    - Math.sin(worldX / 53.0) * amplitude * 0.16;
            hill.lineTo(x, y);
        }
        hill.lineTo(SCENE_WIDTH, GROUND_Y);
        hill.lineTo(0, GROUND_Y);
        hill.closePath();
        g.setColor(color);
        g.fill(hill);
    }

    private static void drawTrees(Graphics2D g, double distance) {
        for (int i = -1; i < SCENE_WIDTH / 170 + 2; i++) {
            double worldX = i * 170.0;
            int x = (int) (worldX - distance * 0.42) % (SCENE_WIDTH + 180);
            if (x < -40) {
                x += SCENE_WIDTH + 180;
            }
            int height = 28 + Math.floorMod(i * 37, 17);
            g.setColor(new Color(82, 71, 48));
            g.fillRect(x + 18, GROUND_Y - height + 8, 8, height);
            g.setColor(new Color(47, 111, 66));
            g.fillRect(x + 4, GROUND_Y - height, 36, 16);
            g.fillRect(x, GROUND_Y - height + 8, 44, 13);
            g.setColor(new Color(107, 166, 72));
            g.fillRect(x + 9, GROUND_Y - height + 2, 20, 5);
        }
    }

    private static void drawEntities(Graphics2D g, GameState game, GameAssets assets) {
        for (Entity entity : new ArrayList<>(game.entities.values())) {
            if (entity.collected || entity.defeated && game.runTime - entity.defeatedAt > 0.55) {
                continue;
            }
            int x = (int) (PLAYER_X + entity.x - game.distance);
            if (x < -35 || x > SCENE_WIDTH + 35) {
                continue;
            }
            int bob = (int) (Math.sin(game.runTime * 4 + entity.id) * 2);
            switch (entity.kind) {
                case COIN -> drawCentered(g, assets.coin, x, 101 + bob, 20, 22);
                case XP -> drawCentered(g, assets.xp, x, 100 + bob, 22, 20);
                case POTION -> drawCentered(g, assets.potion, x, 101 + bob, 21, 25);
                case SWORD -> drawCentered(g, assets.sword, x, 100 + bob, 22, 24);
                case MOB -> drawMob(g, game, assets, entity, x);
            }
        }
    }

    private static void drawMob(Graphics2D g, GameState game, GameAssets assets, Entity entity, int x) {
        BufferedImage[] frames;
        if (entity.goblin) {
            double elapsed = entity.defeated ? game.runTime - entity.defeatedAt : game.runTime;
            frames = entity.defeated ? assets.goblinDefeat : assets.goblinRun;
            int frame = entity.defeated
                    ? Math.min(frames.length - 1, (int) (elapsed / 0.55 * frames.length))
                    : (int) (elapsed * 7 + entity.id) % frames.length;
            drawAtBaseline(g, frames[frame], x, GROUND_Y, 39, 43);
        } else {
            frames = entity.defeated ? assets.slimeDefeat : game.paused ? assets.slimeIdle : assets.slimeBounce;
            int frame = entity.defeated
                    ? Math.min(frames.length - 1, (int) ((game.runTime - entity.defeatedAt) / 0.55 * frames.length))
                    : (int) (game.runTime * 6 + entity.id) % frames.length;
            drawAtBaseline(g, frames[frame], x, GROUND_Y, 38, 34);
        }
        if (!entity.defeated) {
            g.setColor(new Color(45, 37, 45, 200));
            g.fillRect(x - 12, GROUND_Y - 45, 24, 4);
            g.setColor(new Color(224, 67, 68));
            g.fillRect(x - 11, GROUND_Y - 44, Math.max(2, entity.health * 6), 2);
        }
    }

    private static void drawRunner(Graphics2D g, GameState game, GameAssets assets) {
        BufferedImage[] frames = game.attackAnimationTime > 0 ? assets.knightAttack : assets.knightWalk;
        int frame = game.attackAnimationTime > 0
                ? Math.min(frames.length - 1, (int) ((1 - game.attackAnimationTime / 0.42) * frames.length))
                : (int) (game.runTime * 8) % frames.length;
        int x = PLAYER_X + (int) game.playerOffset;
        int baseY = GROUND_Y - (int) game.jumpHeight;
        drawAtBaseline(g, frames[frame], x, baseY, 48, 59);
        if (game.jumpHeight > 0) {
            g.setColor(new Color(28, 35, 43, 100));
            g.fillOval(x - 10, GROUND_Y - 2, 20, 4);
        }
    }

    private static void drawCentered(Graphics2D g, BufferedImage image, int centerX, int centerY, int maxWidth, int maxHeight) {
        double scale = Math.min(maxWidth / (double) image.getWidth(), maxHeight / (double) image.getHeight());
        int width = Math.max(1, (int) (image.getWidth() * scale));
        int height = Math.max(1, (int) (image.getHeight() * scale));
        g.drawImage(image, centerX - width / 2, centerY - height / 2, width, height, null);
    }

    private static void drawAtBaseline(Graphics2D g, BufferedImage image, int centerX, int baseline, int maxWidth, int maxHeight) {
        double scale = Math.min(maxWidth / (double) image.getWidth(), maxHeight / (double) image.getHeight());
        int width = Math.max(1, (int) (image.getWidth() * scale));
        int height = Math.max(1, (int) (image.getHeight() * scale));
        g.drawImage(image, centerX - width / 2, baseline - height, width, height, null);
    }

    private static void drawHud(Graphics2D g, GameState game, GameAssets assets) {
        g.setColor(new Color(23, 34, 49, 220));
        g.fillRect(5, 5, 132, 38);
        drawCentered(g, assets.coin, 18, 17, 16, 16);
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        drawOutlinedText(g, String.format("%05d", game.coins), 29, 23, new Color(255, 223, 102));
        drawCentered(g, assets.xp, 18, 33, 17, 15);
        drawOutlinedText(g, "LEVEL " + game.level(), 29, 38, Color.WHITE);

        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 17));
        drawOutlinedText(g, "STAGE " + game.stage(), SCENE_WIDTH / 2 - 43, 20, Color.WHITE);

        String status = game.paused ? "PAUSED" : game.manualMode() ? "MANUAL" : game.hasPowerup() ? "POWER UP" : "AUTO RUN";
        g.setColor(new Color(23, 34, 49, 220));
        g.fillRect(SCENE_WIDTH - 132, 5, 127, 26);
        drawOutlinedText(g, status, SCENE_WIDTH - 127, 23,
                game.hasPowerup() ? new Color(255, 220, 93) : Color.WHITE);
        g.setColor(new Color(24, 34, 47, 220));
        g.fillRect(SCENE_WIDTH - 81, 32, 76, 22);
        g.setColor(new Color(223, 234, 239));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        g.drawString("_", SCENE_WIDTH - 73, 49);
        g.drawString(game.paused ? "▶" : "Ⅱ", SCENE_WIDTH - 48, 49);
        g.drawString("×", SCENE_WIDTH - 23, 49);

        g.setColor(new Color(23, 34, 49, 200));
        g.fillRect(5, SCENE_HEIGHT - 17, 157, 12);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8));
        drawOutlinedText(g, "A/D MOVE   W JUMP   J ATTACK", 8, SCENE_HEIGHT - 8, Color.WHITE);
    }

    private static void drawOutlinedText(Graphics2D g, String text, int x, int y, Color color) {
        Color old = g.getColor();
        g.setColor(new Color(28, 35, 43));
        g.drawString(text, x + 1, y + 1);
        g.setColor(color);
        g.drawString(text, x, y);
        g.setColor(old);
    }

    private static final class GameAssets {
        private final BufferedImage[] knightWalk;
        private final BufferedImage[] knightAttack;
        private final BufferedImage[] goblinRun;
        private final BufferedImage[] goblinDefeat;
        private final BufferedImage[] slimeBounce;
        private final BufferedImage[] slimeIdle;
        private final BufferedImage[] slimeDefeat;
        private final BufferedImage ground;
        private final BufferedImage cave;
        private final BufferedImage coin;
        private final BufferedImage xp;
        private final BufferedImage potion;
        private final BufferedImage sword;

        private GameAssets(Path root) throws IOException {
            knightWalk = loadFrames(root, "characters/knight/walk", 5);
            knightAttack = loadFrames(root, "characters/knight/attack", 5);
            goblinRun = loadFrames(root, "enemies/goblin/run", 4);
            goblinDefeat = loadFrames(root, "enemies/goblin/hurt-defeat", 5);
            slimeBounce = loadFrames(root, "enemies/slime/bounce", 4);
            slimeIdle = loadFrames(root, "enemies/slime/idle", 4);
            slimeDefeat = loadFrames(root, "enemies/slime/defeat", 4);
            ground = read(root.resolve("terrain/grass-dirt/tile_02.png"));
            cave = read(root.resolve("terrain/cave/scene.png"));
            coin = read(root.resolve("items/coins-and-stacks/row_01/row_01_item_01.png"));
            xp = read(root.resolve("items/ui-and-effects/row_01_item_03.png"));
            potion = read(root.resolve("items/potions/row_01_item_01.png"));
            sword = read(root.resolve("items/weapons/swords/variant_01.png"));
        }

        private static GameAssets load() {
            try {
                return new GameAssets(findAssetRoot());
            } catch (IOException exception) {
                throw new IllegalStateException("Could not load game assets: " + exception.getMessage(), exception);
            }
        }

        private static Path findAssetRoot() throws IOException {
            Path workingDirectory = Paths.get("").toAbsolutePath().normalize().resolve("assets");
            if (Files.isDirectory(workingDirectory)) {
                return workingDirectory;
            }

            try {
                URI location = Main.class.getProtectionDomain().getCodeSource().getLocation().toURI();
                Path classes = Paths.get(location);
                Path besideClasses = classes.resolve("assets");
                if (Files.isDirectory(besideClasses)) {
                    return besideClasses;
                }
                if (classes.getParent() != null) {
                    Path besideOutput = classes.getParent().resolve("assets");
                    if (Files.isDirectory(besideOutput)) {
                        return besideOutput;
                    }
                }
            } catch (Exception exception) {
                throw new IOException("Could not locate the assets directory", exception);
            }
            throw new IOException("Expected an assets directory beside the working directory or compiled classes");
        }

        private static BufferedImage[] loadFrames(Path root, String folder, int count) throws IOException {
            BufferedImage[] frames = new BufferedImage[count];
            for (int frame = 0; frame < count; frame++) {
                String fileName = String.format("%02d.png", frame);
                frames[frame] = read(root.resolve(folder).resolve(fileName));
            }
            return frames;
        }

        private static BufferedImage read(Path path) throws IOException {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) {
                throw new IOException("Unsupported image: " + path);
            }
            return image;
        }
    }

    private static void runSelfTest() {
        GameAssets assets = GameAssets.load();
        require(assets.knightWalk.length == 5 && assets.knightAttack.length == 5, "Knight animation frames were not loaded");
        require(assets.goblinRun.length == 4 && assets.slimeBounce.length == 4, "Enemy animation frames were not loaded");
        require(assets.ground.getWidth() > 0 && assets.cave.getWidth() > 0, "Terrain images were not loaded");

        GameState collection = new GameState();
        Entity coin = new Entity(100, 0, EntityKind.COIN);
        collection.entities.put(coin.id, coin);
        collection.collectItems();
        require(collection.coins == 1 && coin.collected, "Coin collection did not update the score");

        GameState combat = new GameState();
        Entity mob = new Entity(101, 30, EntityKind.MOB, true);
        combat.entities.put(mob.id, mob);
        combat.manualAttack();
        require(mob.health == 1 && !mob.defeated, "Manual attack did not damage the nearby enemy");
        combat.attackTimer = 0;
        combat.weaponBoostTime = 5;
        combat.manualAttack();
        require(mob.defeated && combat.coins == 5 && combat.experience == 20, "Weapon power-up did not defeat and reward the enemy");

        GameState movement = new GameState();
        movement.setMovement(1, true);
        movement.update(0.5);
        require(movement.manualMode() && movement.playerOffset > 0, "Manual movement did not move the runner");
        movement.setMovement(1, false);
        movement.update(4);
        require(!movement.manualMode(), "Manual control did not return to auto mode after inactivity");

        GameState automatic = new GameState();
        Entity autoMob = new Entity(102, 20, EntityKind.MOB);
        automatic.entities.put(autoMob.id, autoMob);
        automatic.update(0.016);
        require(autoMob.health == 1, "Automatic combat did not attack a nearby enemy");
        System.out.println("Self-test passed: assets, collection, powered/manual combat, manual movement, and automatic combat.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
