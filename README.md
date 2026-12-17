# Sudoku (Java)

A desktop Sudoku game built with Java. Every puzzle has exactly one solution, and the whole game runs from a single source file.

## Screenshots

| Start screen | Game screen |
|---|---|
| ![Start screen](screenshots/start.png) | ![Game screen](screenshots/game.png) |

## Features

- Puzzle generator with **Easy, Medium and Hard** levels
- Backtracking solver, so every puzzle has a unique solution
- Undo, erase, hints (3 per game) and a check button
- Timer, score and a pause button
- Optional mistake limit (3 lives)
- Save a game and continue it later
- Keyboard input: click a cell, then type 1-9

## Controls

| Key | Action |
|---|---|
| 1-9 | Enter a number |
| Backspace / Delete | Erase |
| Ctrl+Z | Undo |
| H | Hint |
| P or Space | Pause / resume |
| Arrow keys | Move between cells |

## How to run

You need JDK 17 or newer.

```
cd src
javac SudokuApp.java
java SudokuApp
```

Or open the folder in VS Code (with the Extension Pack for Java) or IntelliJ and run `SudokuApp.java`.

## How the code is organised

| Class | Job |
|---|---|
| `SudokuApp` | Main window and game flow |
| `Board` | Grid state, moves, undo and hints |
| `Generator` | Creates puzzles with one solution |
| `Solver` | Backtracking solver |
| `BoardPanel` | Draws the grid and handles mouse and keyboard |
| `StartDialog`, `MessageDialog` | Start menu and pop-ups |
| `Theme`, `Ui`, `StyledButton`, `InfoCard` | Colours, spacing and custom-drawn components |
| `SaveFile` | Saves and loads a game |

## Ideas for later

- Pencil notes
- Split the code into packages (`model`, `ui`, `storage`)
- Sound and more themes
