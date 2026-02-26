import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Homework 3 - Multi-Threaded Library Book Tracker
 *
 * Usage:
 *   java -cp HW3_MultiThread LibraryBookTrackerMT catalog.txt operations.txt
 *
 * Threads:
 *   Thread 1: CatalogFileReader  -> reads args[0] and fills shared books list
 *   Thread 2: OperationAnalyzer  -> reads args[1] line-by-line and processes operations on same list
 *
 * Order:
 *   fileThread.start(); fileThread.join();
 *   opThread.start();   opThread.join();
 */
public class LibraryBookTrackerMT {

    
    private static int validRecordsProcessed = 0;
    private static int searchResults = 0;
    private static int booksAdded = 0;
    private static int errorsEncountered = 0;

    
    private static final int W_TITLE  = 30;
    private static final int W_AUTHOR = 20;
    private static final int W_ISBN   = 15;
    private static final int W_COPIES = 6;

    public static void main(String[] args) {
        Path catalogPath = null;
        Path operationsPath = null;

       
        List<Book> books = new ArrayList<>();

        try {
            if (args.length < 2) {
                throw new InsufficientArgumentsException("You must provide 2 arguments: <catalog.txt> <operations.txt>");
            }

            String catalogFile = args[0];
            String operationsFile = args[1];

            if (!catalogFile.endsWith(".txt") || !operationsFile.endsWith(".txt")) {
                throw new InvalidFileNameException("Both arguments must end with .txt");
            }

            catalogPath = Paths.get(catalogFile);
            operationsPath = Paths.get(operationsFile);

            createFileIfMissing(catalogPath); 

            // Thread 1
            Thread fileThread = new Thread(new CatalogFileReader(catalogPath, books), "CatalogFileReader");
            fileThread.start();
            fileThread.join(); 

            // Thread 2
            Thread opThread = new Thread(new OperationAnalyzer(operationsPath, catalogPath, books), "OperationAnalyzer");
            opThread.start();
            opThread.join();   

        } catch (BookCatalogException e) {
            errorsEncountered++;
            safeLogRaw(catalogPath, "SETUP ERROR", e.getClass().getSimpleName() + ": " + e.getMessage());
            System.out.println("Error: " + e.getMessage());
        } catch (IOException e) {
            errorsEncountered++;
            safeLogRaw(catalogPath, "IO ERROR", "IOException: " + e.getMessage());
            System.out.println("Error: " + e.getMessage());
        } catch (InterruptedException e) {
            errorsEncountered++;
            safeLogRaw(catalogPath, "INTERRUPTED", "InterruptedException: " + e.getMessage());
            System.out.println("Error: " + e.getMessage());
            Thread.currentThread().interrupt();
        } finally {
            printStatistics();
            System.out.println("Thank you for using the Library Book Tracker.");
        }
    }

    // Thread 1 Runnable 
    private static class CatalogFileReader implements Runnable {
        private final Path catalogPath;
        private final List<Book> books;

        CatalogFileReader(Path catalogPath, List<Book> books) {
            this.catalogPath = catalogPath;
            this.books = books;
        }

        @Override
        public void run() {
            try (BufferedReader reader = Files.newBufferedReader(catalogPath)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String raw = line;

                    if (raw.trim().isEmpty()) {
                        errorsEncountered++;
                        logInvalidLine(catalogPath, raw, new MalformedBookEntryException("Empty line in catalog."));
                        continue;
                    }

                    try {
                        Book b = parseBookRecord(raw);
                        books.add(b);
                        validRecordsProcessed++;
                    } catch (BookCatalogException e) {
                        errorsEncountered++;
                        logInvalidLine(catalogPath, raw, e);
                    }
                }
            } catch (IOException e) {
                errorsEncountered++;
                safeLogRaw(catalogPath, "IO ERROR", "Failed to read catalog: " + e.getMessage());
                System.out.println("Error reading catalog: " + e.getMessage());
            }
        }
    }

    // Thread 2 Runnable 
    private static class OperationAnalyzer implements Runnable {
        private final Path operationsPath;
        private final Path catalogPath;
        private final List<Book> books;

        OperationAnalyzer(Path operationsPath, Path catalogPath, List<Book> books) {
            this.operationsPath = operationsPath;
            this.catalogPath = catalogPath;
            this.books = books;
        }

        @Override
        public void run() {
            if (!Files.exists(operationsPath)) {
                errorsEncountered++;
                safeLogRaw(catalogPath, "INVALID OPERATIONS FILE", "Operations file not found: " + operationsPath);
                System.out.println("Error: operations file not found: " + operationsPath);
                return;
            }

            try (BufferedReader reader = Files.newBufferedReader(operationsPath)) {
                String opLine;
                while ((opLine = reader.readLine()) != null) {
                    String op = opLine.trim();
                    if (op.isEmpty()) continue;

                    try {
                        processOneOperation(op);
                    } catch (BookCatalogException e) {
                        errorsEncountered++;
                        safeLog(catalogPath, "INVALID OPERATION", op, e.getClass().getSimpleName() + ": " + e.getMessage());
                        System.out.println("Error: " + e.getMessage());
                    } catch (IOException e) {
                        errorsEncountered++;
                        safeLog(catalogPath, "IO ERROR", op, "IOException: " + e.getMessage());
                        System.out.println("Error: " + e.getMessage());
                    } catch (Exception e) {
                        errorsEncountered++;
                        safeLog(catalogPath, "UNEXPECTED ERROR", op, String.valueOf(e.getMessage()));
                        System.out.println("Unexpected error: " + e.getMessage());
                    }
                }
            } catch (IOException e) {
                errorsEncountered++;
                safeLogRaw(catalogPath, "IO ERROR", "Failed to read operations: " + e.getMessage());
                System.out.println("Error reading operations: " + e.getMessage());
            }
        }

        private void processOneOperation(String op) throws BookCatalogException, IOException {
            
            if (op.matches("\\d{13}")) {
                doIsbnSearch(books, op);
                return;
            }

            
            if (op.contains(":")) {
                Book newBook = parseBookRecord(op);
                doAddBook(books, newBook, catalogPath);
                return;
            }

            
            doTitleSearch(books, op);
        }
    }

    
    private static void createFileIfMissing(Path p) throws IOException {
        Path parent = p.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        if (!Files.exists(p)) {
            Files.createFile(p);
        }
    }

    private static Book parseBookRecord(String record) throws BookCatalogException {
        String[] parts = record.split(":", -1);
        if (parts.length != 4) {
            throw new MalformedBookEntryException("Book entry must be: Title:Author:ISBN:Copies");
        }

        String title = parts[0].trim();
        String author = parts[1].trim();
        String isbn = parts[2].trim();
        String copiesStr = parts[3].trim();

        if (title.isEmpty())  throw new MalformedBookEntryException("Title is empty.");
        if (author.isEmpty()) throw new MalformedBookEntryException("Author is empty.");
        if (!isbn.matches("\\d{13}")) {
            throw new InvalidISBNException("ISBN must be exactly 13 digits.");
        }

        int copies;
        try {
            copies = Integer.parseInt(copiesStr);
        } catch (NumberFormatException e) {
            throw new MalformedBookEntryException("Copies must be an integer.");
        }
        if (copies <= 0) throw new MalformedBookEntryException("Copies must be > 0.");

        return new Book(title, author, isbn, copies);
    }

    private static void doTitleSearch(List<Book> books, String keyword) {
        printHeader();
        for (Book b : books) {
            if (b.title.toLowerCase().contains(keyword.toLowerCase())) {
                printBook(b);
                searchResults++;
            }
        }
    }

    private static void doIsbnSearch(List<Book> books, String isbn) throws DuplicateISBNException {
        List<Book> matches = new ArrayList<>();
        for (Book b : books) {
            if (b.isbn.equals(isbn)) matches.add(b);
        }
        if (matches.size() > 1) {
            throw new DuplicateISBNException("Duplicate ISBN found in catalog for ISBN search.");
        }

        printHeader();
        if (matches.size() == 1) {
            printBook(matches.get(0));
            searchResults++;
        }
    }

    private static void doAddBook(List<Book> books, Book newBook, Path catalogPath) throws IOException {
        books.add(newBook);
        books.sort(Comparator.comparing(b -> b.title.toLowerCase()));

        try (BufferedWriter writer = Files.newBufferedWriter(catalogPath)) {
            for (Book b : books) {
                writer.write(b.toFileLine());
                writer.newLine();
            }
        }

        printHeader();
        printBook(newBook);
        booksAdded++;
    }

    private static void printHeader() {
        System.out.printf("%-" + W_TITLE + "s %-" + W_AUTHOR + "s %-" + W_ISBN + "s %" + W_COPIES + "s%n",
                "Title", "Author", "ISBN", "Copies");
    }

    private static void printBook(Book b) {
        System.out.printf("%-" + W_TITLE + "s %-" + W_AUTHOR + "s %-" + W_ISBN + "s %" + W_COPIES + "d%n",
                trimToWidth(b.title, W_TITLE),
                trimToWidth(b.author, W_AUTHOR),
                trimToWidth(b.isbn, W_ISBN),
                b.copies);
    }

    private static String trimToWidth(String s, int w) {
        if (s.length() <= w) return s;
        return s.substring(0, w - 1);
    }

    private static void printStatistics() {
        System.out.println();
        System.out.println("Number of valid records processed: " + validRecordsProcessed);
        System.out.println("Number of search results: " + searchResults);
        System.out.println("Number of books added: " + booksAdded);
        System.out.println("Number of errors encountered: " + errorsEncountered);
    }

    
    private static void logInvalidLine(Path catalogPath, String offendingLine, Exception ex) {
        String msg = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        safeLog(catalogPath, "INVALID LINE", offendingLine, msg);
    }

    private static void safeLogRaw(Path catalogPath, String label, String message) {
        safeLog(catalogPath, label, "", message == null ? "" : message);
    }

    private static void safeLog(Path catalogPath, String label, String offendingText, String errorMessage) {
        try {
            Path logPath = getLogPath(catalogPath);
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            String line = "[" + timestamp + "] " + label + ": \"" + offendingText + "\" - " + errorMessage;
            Files.writeString(logPath, line + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) { }
    }

    private static Path getLogPath(Path catalogPath) {
        if (catalogPath == null) return Paths.get("errors.log");
        Path parent = catalogPath.getParent();
        if (parent == null) return Paths.get("errors.log");
        return parent.resolve("errors.log");
    }

    
    private static class Book {
        String title;
        String author;
        String isbn;
        int copies;

        Book(String title, String author, String isbn, int copies) {
            this.title = title;
            this.author = author;
            this.isbn = isbn;
            this.copies = copies;
        }

        String toFileLine() {
            return title + ":" + author + ":" + isbn + ":" + copies;
        }
    }
}


class BookCatalogException extends Exception {
    public BookCatalogException(String message) { super(message); }
}
class InvalidISBNException extends BookCatalogException {
    public InvalidISBNException(String message) { super(message); }
}
class DuplicateISBNException extends BookCatalogException {
    public DuplicateISBNException(String message) { super(message); }
}
class MalformedBookEntryException extends BookCatalogException {
    public MalformedBookEntryException(String message) { super(message); }
}
class InsufficientArgumentsException extends BookCatalogException {
    public InsufficientArgumentsException(String message) { super(message); }
}
class InvalidFileNameException extends BookCatalogException {
    public InvalidFileNameException(String message) { super(message); }
}