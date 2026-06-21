import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        InputExecutor executor = new InputExecutor();

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            String input = scanner.nextLine();

            if (input.equals("exit 0")) {
                break;
            }

            executor.execute(input);
        }

        scanner.close();
    }
}

class InputExecutor {

    public void execute(String input) {
        if (input == null || input.isEmpty()) {
            return;
        }

        List<String> inputs = parseInput(input);

        // Built-in echo command
        if (inputs.get(0).equals("echo")) {
            for (int i = 1; i < inputs.size(); i++) {
                if (i > 1) {
                    System.out.print(" ");
                }
                System.out.print(inputs.get(i));
            }
            System.out.println();
            return;
        }

        // Find executable in PATH
        String path = System.getenv("PATH");
        String[] directories = path.split(":");

        for (String dir : directories) {
            File file = new File(dir, inputs.get(0));

            if (file.exists() && file.canExecute()) {
                ProcessBuilder pb = new ProcessBuilder(inputs);
                pb.inheritIO();

                try {
                    Process process = pb.start();
                    process.waitFor();
                } catch (IOException | InterruptedException e) {
                    // Ignore
                }
                return;
            }
        }

        System.out.println(inputs.get(0) + ": command not found");
    }

    public List<String> parseInput(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean insideSingleQuote = false;

        for (char c : input.toCharArray()) {
            if (c == '\'') {
                insideSingleQuote = !insideSingleQuote;
            } else if (c == ' ' && !insideSingleQuote) {
                if (currentArg.length() > 0) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                }
            } else {
                currentArg.append(c);
            }
        }

        if (currentArg.length() > 0) {
            args.add(currentArg.toString());
        }

        return args;
    }
}