import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static File currentDirectory =
            new File(System.getProperty("user.dir"));

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            String input = scanner.nextLine();

            if (input.equals("exit 0")) {
                break;
            }

            execute(input);
        }

        scanner.close();
    }

    public static void execute(String input) {
        if (input == null || input.isEmpty()) {
            return;
        }

        List<String> inputs = parseInput(input);

        String command = inputs.get(0);

        // echo builtin
        if (command.equals("echo")) {
            for (int i = 1; i < inputs.size(); i++) {
                if (i > 1) {
                    System.out.print(" ");
                }
                System.out.print(inputs.get(i));
            }
            System.out.println();
            return;
        }

        // cd builtin
        if (command.equals("cd")) {
            if (inputs.size() < 2) {
                return;
            }

            String path = inputs.get(1);

            if (path.equals("~")) {
                path = System.getenv("HOME");
            }

            File dir;

            if (new File(path).isAbsolute()) {
                dir = new File(path);
            } else {
                dir = new File(currentDirectory, path);
            }

            if (dir.exists() && dir.isDirectory()) {
                currentDirectory = dir;
            } else {
                System.out.println(
                    "cd: " + path + ": No such file or directory"
                );
            }

            return;
        }

        // external commands
        String[] paths = System.getenv("PATH").split(":");

        for (String p : paths) {
            File executable = new File(p, command);

            if (executable.exists() && executable.canExecute()) {
                try {
                    ProcessBuilder pb = new ProcessBuilder(inputs);

                    // important for cd to work
                    pb.directory(currentDirectory);

                    pb.inheritIO();

                    Process process = pb.start();
                    process.waitFor();
                } catch (IOException | InterruptedException e) {
                    // ignore
                }
                return;
            }
        }

        System.out.println(command + ": command not found");
    }

    public static List<String> parseInput(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean insideSingleQuote = false;

        for (char c : input.toCharArray()) {
            if (c == '\'') {
                insideSingleQuote = !insideSingleQuote;
            } else if (c == ' ' && !insideSingleQuote) {
                if (current.length() > 0) {
                    args.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args;
    }
}