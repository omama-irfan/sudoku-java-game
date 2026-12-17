import javax.swing.*;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.*;
import java.awt.font.TextAttribute;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;

/**
 * Sudoku game (Java Swing).
 *
 * Main window and game flow live in SudokuApp. The supporting classes below it
 * (Board, Generator, Solver, BoardPanel, Theme, StartDialog ...) each have one job.
 */
public class SudokuApp extends JFrame implements BoardActions {
    private static final int MAX_MISTAKES = 3;
    private static final String HELP = "Click a cell, then type 1-9.  Ctrl+Z undo, H hint, P pause.";

    private Board board;
    private GameSettings settings;
    private int seconds;
    private int score;
    private boolean paused;
    private boolean finished;

    private final BoardPanel boardPanel = new BoardPanel(this);
    private final Timer clock = new Timer(1000, null);
    private final Timer statusFade = new Timer(4500, null);

    private DotPanel rootPanel;
    private InfoCard levelCard, mistakesCard, scoreCard;
    private JLabel timerLabel;
    private CaptionLabel captionLabel;
    private IconButton pauseBtn;
    private StyledButton newBtn, undoBtn, eraseBtn, hintBtn, checkBtn, saveBtn;

    public SudokuApp() {
        super("Sudoku");
        buildUi();
        clock.addActionListener(e -> tick());
        statusFade.addActionListener(e -> showHelp());
        statusFade.setRepeats(false);
        pack(); // creates the window frame, so its insets are known
        fitToScreen();
    }

    /** A portrait window. The board shrinks a little on small screens so everything always fits. */
    private void fitToScreen() {
        Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Insets frame = getInsets();
        Insets pad = rootPanel.getInsets();
        int extraW = frame.left + frame.right + pad.left + pad.right;
        int extraH = frame.top + frame.bottom + pad.top + pad.bottom;

        int cell = Math.min(GameLayout.PREFERRED_CELL, GameLayout.cellForHeight(usable.height - 24 - extraH));
        cell = Math.max(GameLayout.MIN_CELL, cell);
        Dimension size = GameLayout.contentSize(cell);
        int h = size.height + extraH;
        setSize(Math.max(size.width + extraW, h), h); // square window: the board sits in the middle with room on both sides

        Dimension min = GameLayout.contentSize(GameLayout.MIN_CELL);
        setMinimumSize(new Dimension(Math.min(min.width + extraW, getWidth()),
                Math.min(min.height + extraH, getHeight())));
        setLocation(usable.x + Math.max(0, (usable.width - getWidth()) / 2),
                usable.y + Math.max(0, (usable.height - getHeight()) / 2));
    }

    /** Shows the start screen first, then opens the game window. */
    public void begin() {
        GameSettings s = StartDialog.show(this, null, false);
        if (s == null) {
            dispose();
            System.exit(0);
            return;
        }
        applySettings(s);
        setVisible(true);
        fitToScreen(); // now the real window borders are known, so measure again
        boardPanel.requestFocusInWindow();
    }

    // ================= UI construction =================

    private void buildUi() {
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        Theme t = Theme.current();
        rootPanel = new DotPanel(new BorderLayout());
        rootPanel.setBorder(BorderFactory.createEmptyBorder(GameLayout.TOP, GameLayout.SIDE,
                GameLayout.BOTTOM, GameLayout.SIDE));
        setContentPane(rootPanel);

        JLabel title = new JLabel("SUDOKU", SwingConstants.CENTER);
        title.setFont(Ui.heroFont(Ui.HERO));
        title.setForeground(t.text);
        title.setBorder(BorderFactory.createEmptyBorder(0, Ui.heroTrackingPad(Ui.HERO), 0, 0));

        captionLabel = new CaptionLabel(HELP);
        captionLabel.setForeground(t.muted);

        // GameLayout needs exactly these five, in this order.
        JPanel content = new JPanel(new GameLayout());
        content.setOpaque(false);
        content.add(title);
        content.add(buildStatsRow());
        content.add(boardPanel);
        content.add(buildButtons());
        content.add(captionLabel);
        rootPanel.add(content, BorderLayout.CENTER);
    }

    /** The row above the board: three separate cards, then the pause button and the timer. */
    private JPanel buildStatsRow() {
        Theme t = Theme.current();
        JPanel row = new JPanel(new BorderLayout(Ui.GAP_M - 2, 0));
        row.setOpaque(false);

        levelCard = InfoCard.stat("Level");
        mistakesCard = InfoCard.stat("Mistakes");
        scoreCard = InfoCard.stat("Score");
        JPanel cards = new JPanel(new GridLayout(1, 3, Ui.GAP_S, 0));
        cards.setOpaque(false);
        cards.add(levelCard);
        cards.add(mistakesCard);
        cards.add(scoreCard);
        row.add(cards, BorderLayout.CENTER);

        pauseBtn = new IconButton(() -> {
            togglePause();
            boardPanel.requestFocusInWindow();
        });
        timerLabel = new JLabel("00:00", SwingConstants.RIGHT);
        timerLabel.setFont(Ui.font(Font.BOLD, 28f));
        timerLabel.setForeground(t.text);
        FontMetrics fm = timerLabel.getFontMetrics(timerLabel.getFont());
        timerLabel.setPreferredSize(new Dimension(fm.stringWidth("88:88") + 2, 40)); // fixed width: no jitter

        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.X_AXIS));
        pauseBtn.setAlignmentY(Component.CENTER_ALIGNMENT);
        timerLabel.setAlignmentY(Component.CENTER_ALIGNMENT);
        right.add(pauseBtn);
        right.add(Box.createHorizontalStrut(Ui.GAP_M - 4));
        right.add(timerLabel);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    /** Six buttons in a 3 x 2 grid under the board. */
    private JPanel buildButtons() {
        JPanel grid = new JPanel(new GridLayout(2, 3, Ui.GAP_S + 2, Ui.BTN_GAP));
        grid.setOpaque(false);
        newBtn = button("New game", this::newGameFlow);
        undoBtn = button("Undo", this::undo);
        eraseBtn = button("Erase", this::erase);
        hintBtn = button("Hint (3)", this::hint);
        checkBtn = button("Check", this::checkPuzzle);
        saveBtn = button("Save", this::saveGame);
        grid.add(newBtn);
        grid.add(undoBtn);
        grid.add(eraseBtn);
        grid.add(hintBtn);
        grid.add(checkBtn);
        grid.add(saveBtn);
        return grid;
    }

    private StyledButton button(String text, Runnable action) {
        StyledButton b = new StyledButton(text);
        b.addActionListener(e -> {
            action.run();
            boardPanel.requestFocusInWindow();
        });
        return b;
    }

    // ================= Game flow =================

    private void applySettings(GameSettings s) {
        if (s.resume) {
            SaveFile.Data saved = SaveFile.read();
            if (saved != null) {
                startGame(saved.board, saved.seconds, saved.score, saved.mistakeLimit);
                return;
            }
        }
        startGame(Board.generate(s.difficulty), 0, 0, s.mistakeLimit);
    }

    private void startGame(Board b, int secs, int points, boolean mistakeLimit) {
        board = b;
        seconds = secs;
        score = points;
        settings = new GameSettings(b.difficulty(), Theme.current(), mistakeLimit, false);
        paused = false;
        finished = false;
        boardPanel.setPaused(false);
        boardPanel.setBoard(board);
        int[] start = board.firstEmptyCell();
        boardPanel.select(start[0], start[1]);
        clock.restart();
        refresh();
        showHelp();
    }

    private void newGameFlow() {
        boolean wasPaused = paused;
        if (!finished && !paused) togglePause();
        GameSettings s = StartDialog.show(this, settings, true);
        if (s == null) {
            if (!wasPaused && !finished && paused) togglePause();
            return;
        }
        applySettings(s);
    }

    private void tick() {
        if (paused || finished) return;
        seconds++;
        timerLabel.setText(Ui.formatTime(seconds));
    }

    private boolean canPlay() {
        if (finished) {
            status("This game is over. Start a new one.");
            return false;
        }
        if (paused) {
            status("The game is paused.");
            return false;
        }
        return true;
    }

    @Override
    public void enter(int digit) {
        if (!canPlay()) return;
        int r = boardPanel.selectedRow(), c = boardPanel.selectedCol();
        if (r < 0) {
            status("Select a cell first.");
            return;
        }
        if (board.isGiven(r, c)) {
            status("That number is part of the puzzle.");
            return;
        }
        Board.Result result = board.place(r, c, digit);
        if (result == Board.Result.MISTAKE) {
            score = Math.max(0, score - 5);
            status(board.hasConflict(r, c)
                    ? "That number is already in this row, column or box."
                    : "That number isn't correct for this cell.");
        } else if (result == Board.Result.OK) {
            score += 10;
        }
        afterMove();
    }

    @Override
    public void erase() {
        if (!canPlay()) return;
        int r = boardPanel.selectedRow(), c = boardPanel.selectedCol();
        if (r < 0 || !board.erase(r, c)) status("Nothing to erase here.");
        afterMove();
    }

    @Override
    public void undo() {
        if (!canPlay()) return;
        if (!board.undo()) status("No moves to undo.");
        afterMove();
    }

    @Override
    public void hint() {
        if (!canPlay()) return;
        if (board.hintsLeft() <= 0) {
            status("No hints left.");
            return;
        }
        int[] target = board.findHintTarget(boardPanel.selectedRow(), boardPanel.selectedCol());
        if (target != null && board.hint(target[0], target[1])) {
            boardPanel.select(target[0], target[1]);
            status("Hint used on row " + (target[0] + 1) + ", column " + (target[1] + 1) + ".");
        }
        afterMove();
    }

    @Override
    public void togglePause() {
        if (finished) return;
        paused = !paused;
        boardPanel.setPaused(paused);
        refresh();
        status(paused ? "Paused. The timer is stopped." : "Back in the game.");
    }

    private void checkPuzzle() {
        if (!canPlay()) return;
        int wrong = board.countErrors();
        int empty = board.countEmpty();
        if (wrong > 0) {
            status(wrong + (wrong == 1 ? " cell looks wrong." : " cells look wrong.") + " They are marked in red.");
        } else {
            status("No mistakes so far. " + empty + " cells to go.");
        }
    }

    private void saveGame() {
        if (finished) {
            status("Finished games can't be saved.");
            return;
        }
        status(SaveFile.write(board, seconds, score, settings.mistakeLimit)
                ? "Game saved." : "Couldn't save the game.");
    }

    private void afterMove() {
        refresh();
        if (board.isSolved()) {
            finish(true);
        } else if (settings.mistakeLimit && board.mistakes() >= MAX_MISTAKES) {
            finish(false);
        }
    }

    private void finish(boolean won) {
        finished = true;
        clock.stop();
        if (won) score += 100;
        refresh();
        int choice;
        if (won) {
            String body = "You finished " + board.difficulty().label() + " in <b>" + Ui.formatTime(seconds)
                    + "</b> with " + board.mistakes() + (board.mistakes() == 1 ? " mistake" : " mistakes")
                    + " and " + (Board.START_HINTS - board.hintsLeft()) + " hints."
                    + "<br><br>Final score: <b>" + score + "</b>";
            choice = MessageDialog.show(this, "Puzzle solved", body, "New game", "Close");
        } else {
            choice = MessageDialog.show(this, "Out of lives",
                    "You made " + MAX_MISTAKES + " mistakes. Every puzzle is solvable, so give it another go.",
                    "New game", "Close");
        }
        if (choice == 0) newGameFlow();
    }

    // ================= View updates =================

    private void refresh() {
        levelCard.setValue(board.difficulty().label());
        scoreCard.setValue(String.valueOf(score));
        mistakesCard.setValue(settings.mistakeLimit
                ? board.mistakes() + " / " + MAX_MISTAKES : String.valueOf(board.mistakes()));
        timerLabel.setText(Ui.formatTime(seconds));
        hintBtn.setText("Hint (" + board.hintsLeft() + ")");
        pauseBtn.setPaused(paused);
        boardPanel.repaint();
    }

    /** Shows a message under the buttons for a few seconds, then the help line comes back. */
    private void status(String message) {
        captionLabel.setForeground(Theme.current().text);
        captionLabel.setText(message);
        statusFade.restart();
    }

    private void showHelp() {
        captionLabel.setForeground(Theme.current().muted);
        captionLabel.setText(HELP);
    }

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        SwingUtilities.invokeLater(() -> new SudokuApp().begin());
    }
}

// ============================================================================================
//  Everything below is supporting code, kept in this file so the project stays a single class file.
// ============================================================================================

/**
 * Stacks the five game parts in one centered column, all as wide as the board frame:
 * title, stats row, board, button grid and help line. The board takes whatever height is left.
 */
final class GameLayout implements LayoutManager {
    static final int MIN_CELL = 36;
    static final int PREFERRED_CELL = 48;
    static final int MAX_CELL = 56;

    // Window margins (kept by the window's content border).
    static final int SIDE = 34;
    static final int TOP = 20;
    static final int BOTTOM = 16;

    private static final int TITLE_H = 54;
    private static final int STATS_H = 54;
    private static final int CAPTION_H = 18;
    private static final int GAP_TITLE = 8;
    private static final int GAP_STATS = 12;
    private static final int GAP_BUTTONS = 18;
    private static final int GAP_CAPTION = 10;
    private static final int BUTTONS_H = 2 * (Ui.BUTTON_H + Ui.LIP) + Ui.BTN_GAP;

    /** Everything except the 9 x 9 cells themselves. */
    private static final int FIXED_H = TITLE_H + GAP_TITLE + STATS_H + GAP_STATS
            + 2 * BoardPanel.FRAME_PAD + Ui.LIP + GAP_BUTTONS + BUTTONS_H + GAP_CAPTION + CAPTION_H;

    @Override public void addLayoutComponent(String name, Component comp) { }
    @Override public void removeLayoutComponent(Component comp) { }

    static Dimension contentSize(int cell) {
        return new Dimension(9 * cell + 2 * BoardPanel.FRAME_PAD, FIXED_H + 9 * cell);
    }

    static int cellForHeight(int height) {
        return (height - FIXED_H) / 9;
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
        return withInsets(parent, contentSize(PREFERRED_CELL));
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
        return withInsets(parent, contentSize(MIN_CELL));
    }

    private Dimension withInsets(Container parent, Dimension d) {
        Insets in = parent.getInsets();
        return new Dimension(d.width + in.left + in.right, d.height + in.top + in.bottom);
    }

    @Override
    public void layoutContainer(Container parent) {
        if (parent.getComponentCount() < 5) return;
        Insets in = parent.getInsets();
        int availW = parent.getWidth() - in.left - in.right;
        int availH = parent.getHeight() - in.top - in.bottom;

        int cell = Math.min(cellForHeight(availH), (availW - 2 * BoardPanel.FRAME_PAD) / 9);
        cell = Math.max(MIN_CELL, Math.min(MAX_CELL, cell));
        Dimension size = contentSize(cell);
        int w = size.width;
        int x = in.left + Math.max(0, (availW - w) / 2);
        int y = in.top + Math.max(0, (availH - size.height) / 2);

        int frame = w; // the frame is as wide as the whole column
        parent.getComponent(0).setBounds(x, y, w, TITLE_H);
        y += TITLE_H + GAP_TITLE;
        parent.getComponent(1).setBounds(x, y, w, STATS_H);
        y += STATS_H + GAP_STATS;
        parent.getComponent(2).setBounds(x, y, w, frame + Ui.LIP);
        y += frame + Ui.LIP + GAP_BUTTONS;
        parent.getComponent(3).setBounds(x, y, w, BUTTONS_H);
        y += BUTTONS_H + GAP_CAPTION;
        parent.getComponent(4).setBounds(x, y, w, CAPTION_H);
    }
}

/** Implemented by the window; the grid calls these when the player types or clicks. */
interface BoardActions {
    void enter(int digit);
    void erase();
    void undo();
    void hint();
    void togglePause();
}

/** Difficulty levels. The number of given numbers controls how hard a puzzle feels. */
enum Difficulty {
    EASY("Easy", 42, "A relaxed warm-up."),
    MEDIUM("Medium", 34, "Needs some real logic."),
    HARD("Hard", 28, "Bring some patience.");

    private final String label;
    private final int clues;
    private final String blurb;

    Difficulty(String label, int clues, String blurb) {
        this.label = label;
        this.clues = clues;
        this.blurb = blurb;
    }

    String label() { return label; }
    int clues() { return clues; }
    String blurb() { return blurb; }

    static Difficulty fromName(String name) {
        try {
            return valueOf(name);
        } catch (Exception e) {
            return MEDIUM;
        }
    }
}

/** What the player picked on the start screen. */
final class GameSettings {
    final Difficulty difficulty;
    final Theme theme;
    final boolean mistakeLimit;
    final boolean resume;

    GameSettings(Difficulty difficulty, Theme theme, boolean mistakeLimit, boolean resume) {
        this.difficulty = difficulty;
        this.theme = theme;
        this.mistakeLimit = mistakeLimit;
        this.resume = resume;
    }
}

/** The color palette. Every custom-painted component reads from Theme.current(). */
final class Theme {
    final String name;
    final Color bg, panel, cell, peer, selected, sameNumber, lineThin, lineBox,
            given, user, error, errorBg, accent, onAccent, text, muted, control, lip, cardLine, ring;

    /** Hex order: bg, panel, cell, peer, selected, sameNumber, lineThin, lineBox, given, user,
     *  error, errorBg, accent, onAccent, text, muted, control, lip, cardLine, ring. */
    private Theme(String name, String... hex) {
        this.name = name;
        Color[] c = new Color[hex.length];
        for (int i = 0; i < hex.length; i++) c[i] = Color.decode(hex[i]);
        bg = c[0]; panel = c[1]; cell = c[2]; peer = c[3]; selected = c[4]; sameNumber = c[5];
        lineThin = c[6]; lineBox = c[7]; given = c[8]; user = c[9]; error = c[10]; errorBg = c[11];
        accent = c[12]; onAccent = c[13]; text = c[14]; muted = c[15]; control = c[16];
        lip = c[17]; cardLine = c[18]; ring = c[19];
    }

    /** Navy window, cyan buttons and board frame, white board, black numbers. */
    static final Theme NAVY = new Theme("Navy",
            "#003868", "#0B4C86", "#FFFFFF", "#E8F7FC", "#8ED9F2", "#BDE8F6", "#C5E6F2", "#000000",
            "#000000", "#0077C2", "#D40000", "#FFD6D6", "#00ACDC", "#FFFFFF", "#FFFFFF", "#9CC3E6",
            "#00ACDC", "#006E94", "#1F77BE", "#003868");

    private static volatile Theme current = NAVY;

    static Theme current() { return current; }

    static void setCurrent(Theme theme) { current = theme; }
}

/** Small shared helpers for fonts, colors, spacing and window dragging. */
final class Ui {
    // One spacing scale and one type scale for the whole app.
    static final int GAP_S = 8;       // between items in a group
    static final int GAP_M = 16;      // between a header and its content
    static final int GAP_L = 24;      // between groups
    static final int PAD = 32;        // padding inside dialogs
    static final int BUTTON_H = 48;   // every button face has the same height
    static final int LIP = 5;         // the dark edge under a button
    static final int BTN_GAP = GAP_M - LIP; // space between two buttons (the lip already takes 5px)
    static final float HERO = 44f;    // the SUDOKU heading
    static final float TITLE = 28f;   // dialog titles
    static final float VALUE = 17f;   // buttons and card values
    static final float BODY = 14f;    // normal text
    static final float SMALL = 12f;   // card labels, captions

    private static final String FAMILY = pickFamily();

    private Ui() {}

    private static String pickFamily() {
        for (String name : new String[]{"Segoe UI", "Inter", "SF Pro Text", "Helvetica Neue"}) {
            if (new Font(name, Font.PLAIN, 12).getFamily().equalsIgnoreCase(name)) return name;
        }
        return Font.SANS_SERIF;
    }

    static Font font(int style, float size) {
        return new Font(FAMILY, style, 12).deriveFont(style, size);
    }

    private static final float TRACKING = 0.17f;

    /** The wide-spaced heading font. */
    static Font heroFont(float size) {
        Map<TextAttribute, Object> a = new HashMap<>();
        a.put(TextAttribute.TRACKING, TRACKING);
        return font(Font.BOLD, size).deriveFont(a);
    }

    /** Extra space the letter-spacing adds after the last letter; used to keep the heading centered. */
    static int heroTrackingPad(float size) {
        return Math.round(size * TRACKING);
    }

    static String formatTime(int totalSeconds) {
        return String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60);
    }

    /** Moves {@code from} towards {@code to} by {@code amount} (0 = from, 1 = to). */
    static Color mix(Color from, Color to, float amount) {
        int r = Math.round(from.getRed() + (to.getRed() - from.getRed()) * amount);
        int g = Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * amount);
        int b = Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * amount);
        return new Color(r, g, b);
    }

    static Color alpha(Color c, int alpha) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
    }

    static void antialias(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    /**
     * Paints a chunky key: a dark lip underneath and the face on top with a white highlight line.
     * A pressed key sinks towards its lip. Returns how far the face moved down (0 or 3).
     */
    static int paintKey(Graphics2D g, int w, int h, Color face, Color lip, boolean pressed, int arc) {
        int faceH = h - LIP;
        int dy = pressed ? 3 : 0;
        g.setColor(lip);
        g.fill(new RoundRectangle2D.Float(0, LIP, w, faceH, arc, arc));
        g.setColor(face);
        g.fill(new RoundRectangle2D.Float(0, dy, w, faceH, arc, arc));
        float inset = w * 0.18f;
        g.setColor(new Color(255, 255, 255, 235));
        g.fill(new RoundRectangle2D.Float(inset, dy + 4, w - 2 * inset, 3, 3, 3));
        return dy;
    }

    /** Lets an undecorated window be dragged by grabbing {@code handle}. */
    static void enableDrag(Window window, Component handle) {
        final Point[] start = new Point[1];
        MouseAdapter drag = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { start[0] = e.getPoint(); }
            @Override public void mouseDragged(MouseEvent e) {
                if (start[0] == null) return;
                Point loc = window.getLocation();
                window.setLocation(loc.x + e.getX() - start[0].x, loc.y + e.getY() - start[0].y);
            }
        };
        handle.addMouseListener(drag);
        handle.addMouseMotionListener(drag);
    }
}

/** Backtracking solver that always branches on the cell with the fewest candidates. */
final class Solver {
    private static final int ALL_DIGITS = 0x3FE; // bits 1..9

    private Solver() {}

    /** Solves in place. With a Random the digit order is shuffled, which is used to build full grids. */
    static boolean solve(int[][] grid, Random rnd) {
        int[] rows = new int[9], cols = new int[9], boxes = new int[9];
        if (!init(grid, rows, cols, boxes)) return false;
        return solveRec(grid, rows, cols, boxes, rnd);
    }

    /** Counts solutions of {@code grid} (left untouched), stopping once {@code limit} is reached. */
    static int countSolutions(int[][] grid, int limit) {
        int[][] g = new int[9][];
        for (int i = 0; i < 9; i++) g[i] = grid[i].clone();
        int[] rows = new int[9], cols = new int[9], boxes = new int[9];
        if (!init(g, rows, cols, boxes)) return 0;
        return count(g, rows, cols, boxes, limit);
    }

    private static boolean init(int[][] g, int[] rows, int[] cols, int[] boxes) {
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                int v = g[r][c];
                if (v == 0) continue;
                int bit = 1 << v, b = (r / 3) * 3 + c / 3;
                if ((rows[r] & bit) != 0 || (cols[c] & bit) != 0 || (boxes[b] & bit) != 0) return false;
                rows[r] |= bit;
                cols[c] |= bit;
                boxes[b] |= bit;
            }
        }
        return true;
    }

    private static boolean solveRec(int[][] g, int[] rows, int[] cols, int[] boxes, Random rnd) {
        int br = -1, bc = -1, bmask = 0, bcnt = 10;
        search:
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if (g[r][c] != 0) continue;
                int mask = ~(rows[r] | cols[c] | boxes[(r / 3) * 3 + c / 3]) & ALL_DIGITS;
                int cnt = Integer.bitCount(mask);
                if (cnt == 0) return false;
                if (cnt < bcnt) {
                    bcnt = cnt; br = r; bc = c; bmask = mask;
                    if (cnt == 1) break search;
                }
            }
        }
        if (br < 0) return true;

        int b = (br / 3) * 3 + bc / 3;
        for (int v : digits(bmask, rnd)) {
            int bit = 1 << v;
            g[br][bc] = v;
            rows[br] |= bit; cols[bc] |= bit; boxes[b] |= bit;
            if (solveRec(g, rows, cols, boxes, rnd)) return true;
            rows[br] &= ~bit; cols[bc] &= ~bit; boxes[b] &= ~bit;
            g[br][bc] = 0;
        }
        return false;
    }

    private static int count(int[][] g, int[] rows, int[] cols, int[] boxes, int limit) {
        int br = -1, bc = -1, bmask = 0, bcnt = 10;
        search:
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if (g[r][c] != 0) continue;
                int mask = ~(rows[r] | cols[c] | boxes[(r / 3) * 3 + c / 3]) & ALL_DIGITS;
                int cnt = Integer.bitCount(mask);
                if (cnt == 0) return 0;
                if (cnt < bcnt) {
                    bcnt = cnt; br = r; bc = c; bmask = mask;
                    if (cnt == 1) break search;
                }
            }
        }
        if (br < 0) return 1;

        int b = (br / 3) * 3 + bc / 3, total = 0;
        for (int v : digits(bmask, null)) {
            int bit = 1 << v;
            g[br][bc] = v;
            rows[br] |= bit; cols[bc] |= bit; boxes[b] |= bit;
            total += count(g, rows, cols, boxes, limit - total);
            rows[br] &= ~bit; cols[bc] &= ~bit; boxes[b] &= ~bit;
            g[br][bc] = 0;
            if (total >= limit) break;
        }
        return total;
    }

    private static List<Integer> digits(int mask, Random rnd) {
        List<Integer> list = new ArrayList<>();
        for (int v = 1; v <= 9; v++) {
            if ((mask & (1 << v)) != 0) list.add(v);
        }
        if (rnd != null) Collections.shuffle(list, rnd);
        return list;
    }
}

/** Builds puzzles that always have exactly one solution. */
final class Generator {
    final int[][] puzzle;
    final int[][] solution;

    private Generator(int[][] puzzle, int[][] solution) {
        this.puzzle = puzzle;
        this.solution = solution;
    }

    /** Fills a full grid at random, then removes numbers while the puzzle stays uniquely solvable. */
    static Generator generate(Difficulty difficulty) {
        Random rnd = new Random();

        int[][] solution = new int[9][9];
        Solver.solve(solution, rnd);

        int[][] puzzle = new int[9][9];
        for (int i = 0; i < 9; i++) puzzle[i] = solution[i].clone();

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 81; i++) order.add(i);
        Collections.shuffle(order, rnd);

        int clues = 81;
        for (int idx : order) {
            if (clues <= difficulty.clues()) break;
            int r = idx / 9, c = idx % 9;
            int backup = puzzle[r][c];
            puzzle[r][c] = 0;
            if (Solver.countSolutions(puzzle, 2) != 1) {
                puzzle[r][c] = backup;   // removing it would allow more than one solution
            } else {
                clues--;
            }
        }
        return new Generator(puzzle, solution);
    }
}

/** The game model: numbers, hidden solution, undo history, mistakes and hints. No Swing code. */
final class Board {
    enum Result { IGNORED, OK, MISTAKE }

    static final int START_HINTS = 3;
    private static final int MAX_UNDO = 300;
    private static final Random RNG = new Random();

    private final Difficulty difficulty;
    private final int[][] values;
    private final int[][] solution;
    private final boolean[][] given;
    private final Deque<int[][]> undoStack = new ArrayDeque<>();
    private int mistakes;
    private int hintsLeft;

    static Board generate(Difficulty difficulty) {
        Generator g = Generator.generate(difficulty);
        boolean[][] given = new boolean[9][9];
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) given[r][c] = g.puzzle[r][c] != 0;
        }
        return new Board(difficulty, g.puzzle, g.solution, given, 0, START_HINTS);
    }

    Board(Difficulty difficulty, int[][] values, int[][] solution, boolean[][] given, int mistakes, int hintsLeft) {
        this.difficulty = difficulty;
        this.values = values;
        this.solution = solution;
        this.given = given;
        this.mistakes = mistakes;
        this.hintsLeft = hintsLeft;
    }

    // ---- queries ----

    Difficulty difficulty() { return difficulty; }
    int value(int r, int c) { return values[r][c]; }
    int solutionAt(int r, int c) { return solution[r][c]; }
    boolean isGiven(int r, int c) { return given[r][c]; }
    int mistakes() { return mistakes; }
    int hintsLeft() { return hintsLeft; }

    /** True when the same number already appears in this cell's row, column or 3x3 box. */
    boolean hasConflict(int r, int c) {
        int v = values[r][c];
        if (v == 0) return false;
        for (int i = 0; i < 9; i++) {
            if (i != c && values[r][i] == v) return true;
            if (i != r && values[i][c] == v) return true;
        }
        int br = r / 3 * 3, bc = c / 3 * 3;
        for (int i = br; i < br + 3; i++) {
            for (int j = bc; j < bc + 3; j++) {
                if ((i != r || j != c) && values[i][j] == v) return true;
            }
        }
        return false;
    }

    /** A number you typed is an error if it breaks a row/column/box rule or isn't the right answer. */
    boolean isError(int r, int c) {
        return !given[r][c] && values[r][c] != 0 && (values[r][c] != solution[r][c] || hasConflict(r, c));
    }

    int countErrors() {
        int n = 0;
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) if (isError(r, c)) n++;
        }
        return n;
    }

    int countEmpty() {
        int n = 0;
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) if (values[r][c] == 0) n++;
        }
        return n;
    }

    boolean isSolved() {
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) if (values[r][c] != solution[r][c]) return false;
        }
        return true;
    }

    /** How many copies of {@code digit} are still missing from the board. */
    int remaining(int digit) {
        int placed = 0;
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) if (values[r][c] == digit && solution[r][c] == digit) placed++;
        }
        return 9 - placed;
    }

    int[] firstEmptyCell() {
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) if (values[r][c] == 0) return new int[]{r, c};
        }
        return new int[]{4, 4};
    }

    /** Picks the selected cell if it can be hinted, otherwise a random unsolved cell. */
    int[] findHintTarget(int r, int c) {
        if (r >= 0 && !given[r][c] && values[r][c] != solution[r][c]) return new int[]{r, c};
        List<int[]> open = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            for (int j = 0; j < 9; j++) {
                if (!given[i][j] && values[i][j] != solution[i][j]) open.add(new int[]{i, j});
            }
        }
        return open.isEmpty() ? null : open.get(RNG.nextInt(open.size()));
    }

    // ---- moves ----

    Result place(int r, int c, int digit) {
        if (given[r][c] || values[r][c] == digit) return Result.IGNORED;
        pushUndo();
        values[r][c] = digit;
        if (digit != solution[r][c]) {
            mistakes++;
            return Result.MISTAKE;
        }
        return Result.OK;
    }

    boolean erase(int r, int c) {
        if (given[r][c] || values[r][c] == 0) return false;
        pushUndo();
        values[r][c] = 0;
        return true;
    }

    /** Fills a cell with its correct number. */
    boolean hint(int r, int c) {
        if (hintsLeft <= 0 || given[r][c] || values[r][c] == solution[r][c]) return false;
        pushUndo();
        values[r][c] = solution[r][c];
        hintsLeft--;
        return true;
    }

    boolean undo() {
        if (undoStack.isEmpty()) return false;
        int[][] snap = undoStack.pop();
        for (int r = 0; r < 9; r++) values[r] = snap[r].clone();
        return true;
    }

    private void pushUndo() {
        int[][] snap = new int[9][];
        for (int r = 0; r < 9; r++) snap[r] = values[r].clone();
        undoStack.push(snap);
        if (undoStack.size() > MAX_UNDO) undoStack.removeLast();
    }

    // ---- raw access for SaveFile ----

    int[][] rawValues() { return values; }
    int[][] rawSolution() { return solution; }
    boolean[][] rawGiven() { return given; }
}

/** Reads and writes sudoku_save.txt next to the program (same file name as before). */
final class SaveFile {
    static final String FILE = "sudoku_save.txt";

    static final class Data {
        final Board board;
        final int seconds;
        final int score;
        final boolean mistakeLimit;

        Data(Board board, int seconds, int score, boolean mistakeLimit) {
            this.board = board;
            this.seconds = seconds;
            this.score = score;
            this.mistakeLimit = mistakeLimit;
        }
    }

    private SaveFile() {}

    static boolean write(Board b, int seconds, int score, boolean mistakeLimit) {
        Properties p = new Properties();
        p.setProperty("difficulty", b.difficulty().name());
        p.setProperty("seconds", String.valueOf(seconds));
        p.setProperty("score", String.valueOf(score));
        p.setProperty("mistakes", String.valueOf(b.mistakes()));
        p.setProperty("hints", String.valueOf(b.hintsLeft()));
        p.setProperty("limit", String.valueOf(mistakeLimit));
        p.setProperty("values", digits(b.rawValues()));
        p.setProperty("solution", digits(b.rawSolution()));
        p.setProperty("given", flags(b.rawGiven()));
        try (OutputStream out = new FileOutputStream(FILE)) {
            p.store(out, "Sudoku save");
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Returns the saved game, or null when there is no (valid) save file. */
    static Data read() {
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(FILE)) {
            p.load(in);
            Difficulty d = Difficulty.fromName(p.getProperty("difficulty"));
            int[][] values = parseDigits(p.getProperty("values"));
            int[][] solution = parseDigits(p.getProperty("solution"));
            boolean[][] given = parseFlags(p.getProperty("given"));
            int mistakes = Integer.parseInt(p.getProperty("mistakes"));
            int hints = Integer.parseInt(p.getProperty("hints"));
            Board board = new Board(d, values, solution, given, mistakes, hints);
            return new Data(board, Integer.parseInt(p.getProperty("seconds")),
                    Integer.parseInt(p.getProperty("score", "0")),
                    Boolean.parseBoolean(p.getProperty("limit")));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static boolean exists() {
        return new java.io.File(FILE).exists();
    }

    private static String digits(int[][] g) {
        StringBuilder sb = new StringBuilder();
        for (int[] row : g) for (int v : row) sb.append(v);
        return sb.toString();
    }

    private static String flags(boolean[][] g) {
        StringBuilder sb = new StringBuilder();
        for (boolean[] row : g) for (boolean v : row) sb.append(v ? '1' : '0');
        return sb.toString();
    }

    private static int[][] parseDigits(String s) {
        if (s == null || s.length() != 81) throw new IllegalArgumentException("bad save");
        int[][] g = new int[9][9];
        for (int i = 0; i < 81; i++) g[i / 9][i % 9] = s.charAt(i) - '0';
        return g;
    }

    private static boolean[][] parseFlags(String s) {
        if (s == null || s.length() != 81) throw new IllegalArgumentException("bad save");
        boolean[][] g = new boolean[9][9];
        for (int i = 0; i < 81; i++) g[i / 9][i % 9] = s.charAt(i) == '1';
        return g;
    }
}

/** Draws the 9x9 grid inside a cyan frame and turns mouse and keyboard input into BoardActions. */
final class BoardPanel extends JPanel {
    static final int FRAME_PAD = 10;   // cyan frame thickness around the grid

    private final BoardActions actions;
    private Board board;
    private int selRow = -1;
    private int selCol = -1;
    private boolean paused;

    BoardPanel(BoardActions actions) {
        this.actions = actions;
        setOpaque(false);
        setFocusable(true);
        int side = 9 * GameLayout.PREFERRED_CELL + 2 * FRAME_PAD;
        setPreferredSize(new Dimension(side, side + Ui.LIP));
        setMinimumSize(new Dimension(9 * GameLayout.MIN_CELL + 2 * FRAME_PAD,
                9 * GameLayout.MIN_CELL + 2 * FRAME_PAD + Ui.LIP));
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                pick(e.getX(), e.getY());
            }
        });
        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) { handleKey(e); }
        });
    }

    void setBoard(Board board) {
        this.board = board;
        repaint();
    }

    void setPaused(boolean paused) {
        this.paused = paused;
        repaint();
    }

    void select(int row, int col) {
        selRow = row;
        selCol = col;
        repaint();
    }

    int selectedRow() { return selRow; }
    int selectedCol() { return selCol; }

    // ---- input ----

    private void pick(int x, int y) {
        if (paused || board == null) return;
        int cs = cellSize();
        int px = x - originX(), py = y - originY();
        if (px < 0 || py < 0 || px >= cs * 9 || py >= cs * 9) return;
        select(py / cs, px / cs);
    }

    private void handleKey(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.VK_P || k == KeyEvent.VK_SPACE) {
            actions.togglePause();
            return;
        }
        if (paused) return;
        if (e.isControlDown() && k == KeyEvent.VK_Z) {
            actions.undo();
        } else if (k >= KeyEvent.VK_1 && k <= KeyEvent.VK_9) {
            actions.enter(k - KeyEvent.VK_0);
        } else if (k >= KeyEvent.VK_NUMPAD1 && k <= KeyEvent.VK_NUMPAD9) {
            actions.enter(k - KeyEvent.VK_NUMPAD0);
        } else if (k == KeyEvent.VK_BACK_SPACE || k == KeyEvent.VK_DELETE
                || k == KeyEvent.VK_0 || k == KeyEvent.VK_NUMPAD0) {
            actions.erase();
        } else if (k == KeyEvent.VK_H) {
            actions.hint();
        } else if (k == KeyEvent.VK_UP) {
            moveSelection(-1, 0);
        } else if (k == KeyEvent.VK_DOWN) {
            moveSelection(1, 0);
        } else if (k == KeyEvent.VK_LEFT) {
            moveSelection(0, -1);
        } else if (k == KeyEvent.VK_RIGHT) {
            moveSelection(0, 1);
        }
    }

    private void moveSelection(int dr, int dc) {
        if (selRow < 0) {
            select(4, 4);
        } else {
            select(Math.floorMod(selRow + dr, 9), Math.floorMod(selCol + dc, 9));
        }
    }

    // ---- geometry ----

    private int cellSize() {
        return Math.max(10, (Math.min(getWidth(), getHeight() - Ui.LIP) - 2 * FRAME_PAD) / 9);
    }
    private int frameSide() { return cellSize() * 9 + 2 * FRAME_PAD; }
    private int frameX() { return (getWidth() - frameSide()) / 2; }
    private int originX() { return frameX() + FRAME_PAD; }
    private int originY() { return FRAME_PAD; }

    // ---- painting ----

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        Theme t = Theme.current();

        int cs = cellSize(), x0 = originX(), y0 = originY(), side = cs * 9;
        int fx = frameX(), fs = frameSide();

        // the cyan frame with its dark lip underneath
        g.setColor(t.lip);
        g.fill(new RoundRectangle2D.Float(fx, Ui.LIP, fs, fs, 12, 12));
        g.setColor(t.accent);
        g.fill(new RoundRectangle2D.Float(fx, 0, fs, fs, 12, 12));
        g.setColor(t.cell);
        g.fillRect(x0, y0, side, side);

        if (board == null) {
            g.dispose();
            return;
        }

        int selVal = selRow >= 0 ? board.value(selRow, selCol) : 0;
        Font numFont = Ui.font(Font.BOLD, cs * 0.70f);

        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                int x = x0 + c * cs, y = y0 + r * cs;
                boolean error = board.isError(r, c);
                boolean isSel = r == selRow && c == selCol;

                Color fill = t.cell;
                if (selRow >= 0) {
                    boolean peer = r == selRow || c == selCol
                            || (r / 3 == selRow / 3 && c / 3 == selCol / 3);
                    if (peer) fill = t.peer;
                    if (selVal != 0 && board.value(r, c) == selVal) fill = t.sameNumber;
                }
                if (error) fill = t.errorBg;
                if (isSel) fill = error ? Ui.mix(t.errorBg, t.selected, 0.5f) : t.selected;
                g.setColor(fill);
                g.fillRect(x, y, cs, cs);

                int v = board.value(r, c);
                if (paused || v == 0) continue;
                g.setFont(numFont);
                g.setColor(error ? t.error : (board.isGiven(r, c) ? t.given : t.user));
                FontMetrics fm = g.getFontMetrics();
                String s = String.valueOf(v);
                g.drawString(s, x + (cs - fm.stringWidth(s)) / 2,
                        y + (cs + fm.getAscent() - fm.getDescent()) / 2);
            }
        }

        // thin cell lines, then the thick cyan lines between the 3 x 3 boxes
        if (!paused) {
            g.setColor(t.lineThin);
            g.setStroke(new BasicStroke(1f));
            for (int i = 1; i < 9; i++) {
                if (i % 3 == 0) continue;
                g.drawLine(x0 + i * cs, y0, x0 + i * cs, y0 + side);
                g.drawLine(x0, y0 + i * cs, x0 + side, y0 + i * cs);
            }
            g.setColor(t.lineBox);
            g.setStroke(new BasicStroke(Math.max(2f, cs / 16f)));
            for (int i = 1; i <= 2; i++) {
                g.drawLine(x0 + i * 3 * cs, y0, x0 + i * 3 * cs, y0 + side);
                g.drawLine(x0, y0 + i * 3 * cs, x0 + side, y0 + i * 3 * cs);
            }
        }

        if (selRow >= 0 && !paused) {
            g.setColor(t.ring);
            g.setStroke(new BasicStroke(3f));
            g.draw(new Rectangle2D.Float(x0 + selCol * cs + 1.5f, y0 + selRow * cs + 1.5f, cs - 3f, cs - 3f));
        }

        if (paused) {
            g.setColor(t.cell);
            g.fillRect(x0, y0, side, side);
            g.setFont(Ui.font(Font.BOLD, cs * 0.8f));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(t.bg);
            g.drawString("Paused", x0 + (side - fm.stringWidth("Paused")) / 2, y0 + side / 2);
            g.setFont(Ui.font(Font.PLAIN, cs * 0.32f));
            fm = g.getFontMetrics();
            String hint = "Press P or the pause button to keep playing";
            g.setColor(Ui.mix(t.bg, Color.WHITE, 0.4f));
            g.drawString(hint, x0 + (side - fm.stringWidth(hint)) / 2, y0 + side / 2 + cs * 0.75f);
        }
        g.dispose();
    }
}

/** A panel with the navy background and a faint dot pattern. */
final class DotPanel extends JPanel {
    DotPanel() {
        setOpaque(true);
    }

    DotPanel(LayoutManager layout) {
        super(layout);
        setOpaque(true);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        g.setColor(Theme.current().bg);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(new Color(255, 255, 255, 18));
        for (int x = 8; x < getWidth(); x += 16) {
            for (int y = 8; y < getHeight(); y += 16) {
                g.fill(new Ellipse2D.Float(x - 1.4f, y - 1.4f, 2.8f, 2.8f));
            }
        }
        g.dispose();
    }
}

/**
 * A flat rounded card. STAT shows a small label over a bold value (Level, Mistakes, Score);
 * OPTION shows the label on the left and a bold value on the right, and can be clicked.
 */
final class InfoCard extends JComponent {
    private enum Mode { STAT, OPTION }

    private final Mode mode;
    private final String label;
    private String value = " ";
    private boolean hover;

    private InfoCard(Mode mode, String label, Runnable action) {
        this.mode = mode;
        this.label = label;
        setOpaque(false);
        if (action != null) {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { action.run(); }
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
        }
    }

    static InfoCard stat(String label) {
        return new InfoCard(Mode.STAT, label, null);
    }

    static InfoCard option(String label, Runnable action) {
        return new InfoCard(Mode.OPTION, label, action);
    }

    void setValue(String value) {
        this.value = value;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        Theme t = Theme.current();
        int w = getWidth(), h = getHeight();

        g.setColor(hover ? Ui.mix(t.panel, Color.WHITE, 0.08f) : t.panel);
        g.fill(new RoundRectangle2D.Float(0, 0, w, h, 12, 12));
        g.setColor(t.cardLine);
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 12, 12));

        if (mode == Mode.STAT) {
            int padX = 12;
            Font small = Ui.font(Font.PLAIN, Ui.SMALL);
            FontMetrics sfm = g.getFontMetrics(small);
            float size = Ui.VALUE;
            Font big = Ui.font(Font.BOLD, size);
            FontMetrics bfm = g.getFontMetrics(big);
            while (size > 10f && bfm.stringWidth(value) > w - 2 * padX) { // long values shrink instead of clipping
                size -= 1f;
                big = Ui.font(Font.BOLD, size);
                bfm = g.getFontMetrics(big);
            }
            float lsize = Ui.SMALL;
            while (lsize > 9f && sfm.stringWidth(label) > w - 2 * padX) { // same for the small label
                lsize -= 1f;
                small = Ui.font(Font.PLAIN, lsize);
                sfm = g.getFontMetrics(small);
            }
            int top = (h - sfm.getHeight() - bfm.getHeight()) / 2;
            g.setFont(small);
            g.setColor(t.muted);
            g.drawString(label, padX, top + sfm.getAscent());
            g.setFont(big);
            g.setColor(t.text);
            g.drawString(value, padX, top + sfm.getHeight() + bfm.getAscent());
        } else {
            int padX = 16;
            Font small = Ui.font(Font.PLAIN, Ui.BODY);
            FontMetrics sfm = g.getFontMetrics(small);
            Font big = Ui.font(Font.BOLD, Ui.VALUE);
            FontMetrics bfm = g.getFontMetrics(big);
            g.setFont(small);
            g.setColor(t.muted);
            g.drawString(label, padX, (h - sfm.getHeight()) / 2 + sfm.getAscent());
            g.setFont(big);
            g.setColor(t.text);
            g.drawString(value, w - padX - bfm.stringWidth(value), (h - bfm.getHeight()) / 2 + bfm.getAscent());
        }
        g.dispose();
    }
}

/** The cyan 3D button: a dark lip underneath, a white highlight line on top. */
final class StyledButton extends JButton {
    private String sideText;

    StyledButton(String text) {
        super(text);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setFocusable(false);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Ui.font(Font.BOLD, Ui.VALUE));
        setPreferredSize(new Dimension(120, Ui.BUTTON_H + Ui.LIP));
    }

    /** Small text on the right edge, for example the saved game's level and time (null for none). */
    void setSideText(String sideText) {
        this.sideText = sideText;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        Theme t = Theme.current();
        ButtonModel m = getModel();
        int w = getWidth(), h = getHeight();

        Color face = m.isRollover() ? Ui.mix(t.control, Color.WHITE, 0.12f) : t.control;
        int dy = Ui.paintKey(g, w, h, face, t.lip, m.isPressed(), 14);
        int faceH = h - Ui.LIP;

        Font main = getFont();
        FontMetrics fm = g.getFontMetrics(main);
        String text = getText() == null ? "" : getText();
        g.setFont(main);
        g.setColor(t.onAccent);
        g.drawString(text, (w - fm.stringWidth(text)) / 2, dy + (faceH - fm.getHeight()) / 2 + fm.getAscent() + 1);

        if (sideText != null) {
            Font small = main.deriveFont(Font.PLAIN, Ui.SMALL);
            FontMetrics sfm = g.getFontMetrics(small);
            g.setFont(small);
            g.setColor(Ui.alpha(t.onAccent, 225));
            g.drawString(sideText, w - 14 - sfm.stringWidth(sideText),
                    dy + (faceH - sfm.getHeight()) / 2 + sfm.getAscent() + 1);
        }
        g.dispose();
    }
}

/** The square pause button. Shows two bars while playing and a triangle while paused. */
final class IconButton extends JButton {
    private boolean paused;

    IconButton(Runnable action) {
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setFocusable(false);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        Dimension d = new Dimension(42, 38 + Ui.LIP);
        setPreferredSize(d);
        setMinimumSize(d);
        setMaximumSize(d);
        setToolTipText("Pause (P)");
        addActionListener(e -> action.run());
    }

    void setPaused(boolean paused) {
        this.paused = paused;
        setToolTipText(paused ? "Resume (P)" : "Pause (P)");
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        Theme t = Theme.current();
        ButtonModel m = getModel();
        int w = getWidth(), h = getHeight();

        Color face = m.isRollover() ? Ui.mix(t.control, Color.WHITE, 0.12f) : t.control;
        int dy = Ui.paintKey(g, w, h, face, t.lip, m.isPressed(), 11);
        float cx = w / 2f;
        float cy = dy + (h - Ui.LIP) / 2f + 2f;

        g.setColor(t.onAccent);
        if (paused) {
            Path2D tri = new Path2D.Float();
            tri.moveTo(cx - 4, cy - 8);
            tri.lineTo(cx + 8, cy);
            tri.lineTo(cx - 4, cy + 8);
            tri.closePath();
            g.fill(tri);
        } else {
            g.fill(new RoundRectangle2D.Float(cx - 7.5f, cy - 7.5f, 5, 15, 2, 2));
            g.fill(new RoundRectangle2D.Float(cx + 2.5f, cy - 7.5f, 5, 15, 2, 2));
        }
        g.dispose();
    }
}

/** One centered line of small text that shrinks a little instead of being cut off. */
final class CaptionLabel extends JLabel {
    CaptionLabel(String text) {
        super(text, SwingConstants.CENTER);
        setFont(Ui.font(Font.PLAIN, Ui.SMALL));
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Ui.antialias(g);
        String text = getText() == null ? "" : getText();
        float size = Ui.SMALL;
        Font f = Ui.font(Font.PLAIN, size);
        FontMetrics fm = g.getFontMetrics(f);
        while (size > 9f && fm.stringWidth(text) > getWidth()) {
            size -= 0.5f;
            f = Ui.font(Font.PLAIN, size);
            fm = g.getFontMetrics(f);
        }
        g.setFont(f);
        g.setColor(getForeground());
        g.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        g.dispose();
    }
}

/** Themed replacement for JOptionPane. */
final class MessageDialog {
    private MessageDialog() {}

    /** Shows a message and returns the index of the clicked button (-1 if dismissed with Esc). */
    static int show(Window owner, String title, String body, String... buttons) {
        Theme t = Theme.current();
        JDialog dialog = new JDialog(owner, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setUndecorated(true);
        final int[] result = {-1};

        DotPanel root = new DotPanel(new BorderLayout(0, Ui.GAP_L));
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(t.cardLine, 1),
                BorderFactory.createEmptyBorder(Ui.PAD, Ui.PAD, Ui.PAD, Ui.PAD)));

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(Ui.font(Font.BOLD, Ui.TITLE));
        titleLabel.setForeground(t.text);
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel bodyLabel = new JLabel("<html><body style='width:300px'>" + body + "</body></html>");
        bodyLabel.setFont(Ui.font(Font.PLAIN, Ui.BODY));
        bodyLabel.setForeground(Ui.mix(t.muted, Color.WHITE, 0.45f));
        bodyLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        text.add(titleLabel);
        text.add(Box.createVerticalStrut(Ui.GAP_S));
        text.add(bodyLabel);
        root.add(text, BorderLayout.CENTER);

        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, Ui.GAP_S, 0));
        row.setOpaque(false);
        for (int i = 0; i < buttons.length; i++) {
            final int index = i;
            StyledButton b = new StyledButton(buttons[i]);
            b.setPreferredSize(new Dimension(Math.max(104, buttons[i].length() * 10 + 40), Ui.BUTTON_H + Ui.LIP));
            b.addActionListener(e -> {
                result[0] = index;
                dialog.dispose();
            });
            row.add(b);
        }
        root.add(row, BorderLayout.SOUTH);

        root.registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        Ui.enableDrag(dialog, root);

        dialog.setContentPane(root);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return result[0];
    }
}

/** The start screen: a compact navy menu, one option under another. */
final class StartDialog {
    private static final int BUTTON_WIDTH = 312;
    private static final int CARD_GAP = Ui.GAP_M;     // between two flat cards, or a card and a button

    private final JDialog dialog;
    private final DotPanel root = new DotPanel();

    private InfoCard difficultyCard;
    private InfoCard limitCard;
    private Difficulty difficulty;
    private boolean mistakeLimit;
    private GameSettings result;

    static GameSettings show(Window owner, GameSettings previous, boolean canCancel) {
        StartDialog d = new StartDialog(owner, previous, canCancel);
        d.dialog.setVisible(true);
        return d.result;
    }

    private StartDialog(Window owner, GameSettings previous, boolean canCancel) {
        Theme t = Theme.current();
        difficulty = previous == null ? Difficulty.MEDIUM : previous.difficulty;
        mistakeLimit = previous == null || previous.mistakeLimit;

        dialog = new JDialog(owner, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setUndecorated(true);
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(t.cardLine, 1),
                BorderFactory.createEmptyBorder(Ui.PAD, Ui.PAD + 2, Ui.PAD + 2, Ui.PAD + 2)));

        // heading
        JLabel title = new JLabel("SUDOKU");
        title.setFont(Ui.heroFont(46f));
        title.setForeground(t.text);
        title.setBorder(BorderFactory.createEmptyBorder(0, Ui.heroTrackingPad(46f), 0, 0));
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        add(title, Ui.GAP_S);
        JLabel sub = new JLabel("Choose how you want to play");
        sub.setFont(Ui.font(Font.PLAIN, Ui.BODY));
        sub.setForeground(t.muted);
        sub.setAlignmentX(Component.CENTER_ALIGNMENT);
        add(sub, 22);

        // start or continue
        Runnable start = () -> {
            result = new GameSettings(difficulty, Theme.current(), mistakeLimit, false);
            dialog.dispose();
        };
        add(menuButton("Start game", null, start), Ui.BTN_GAP);
        SaveFile.Data saved = SaveFile.exists() ? SaveFile.read() : null;
        if (saved != null) {
            add(menuButton("Continue", saved.board.difficulty().label() + " · " + Ui.formatTime(saved.seconds),
                    () -> {
                        result = new GameSettings(saved.board.difficulty(), Theme.current(), saved.mistakeLimit, true);
                        dialog.dispose();
                    }), Ui.BTN_GAP);
        }

        // options: click a card to change it
        difficultyCard = InfoCard.option("Difficulty", () -> {
            Difficulty[] all = Difficulty.values();
            difficulty = all[(difficulty.ordinal() + 1) % all.length];
            refreshOptions();
        });
        add(sized(difficultyCard), CARD_GAP);
        limitCard = InfoCard.option("Mistake limit", () -> {
            mistakeLimit = !mistakeLimit;
            refreshOptions();
        });
        add(sized(limitCard), CARD_GAP);

        // leave
        add(menuButton(canCancel ? "Cancel" : "Quit", null, this::cancel), 0);

        root.registerKeyboardAction(e -> start.run(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        if (canCancel) {
            root.registerKeyboardAction(e -> cancel(),
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        }
        Ui.enableDrag(dialog, root);

        refreshOptions();
        dialog.setContentPane(root);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
    }

    // ---- building helpers ----

    private StyledButton menuButton(String text, String sideText, Runnable action) {
        StyledButton b = new StyledButton(text);
        b.setSideText(sideText);
        b.setAlignmentX(Component.CENTER_ALIGNMENT);
        Dimension d = new Dimension(BUTTON_WIDTH, Ui.BUTTON_H + Ui.LIP);
        b.setPreferredSize(d);
        b.setMaximumSize(d);
        b.addActionListener(e -> action.run());
        return b;
    }

    private InfoCard sized(InfoCard card) {
        Dimension d = new Dimension(BUTTON_WIDTH, Ui.BUTTON_H);
        card.setPreferredSize(d);
        card.setMaximumSize(d);
        card.setAlignmentX(Component.CENTER_ALIGNMENT);
        return card;
    }

    private void add(JComponent c, int spaceAfter) {
        root.add(c);
        if (spaceAfter > 0) root.add(Box.createVerticalStrut(spaceAfter));
    }

    // ---- state ----

    private void refreshOptions() {
        difficultyCard.setValue(difficulty.label() + "  ›");
        limitCard.setValue((mistakeLimit ? "3 lives" : "Off") + "  ›");
    }

    private void cancel() {
        result = null;
        dialog.dispose();
    }
}
