import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * LibraryBookTracker
 *
 * Usage:
 *   java LibraryBookTracker <catalogFile.txt> <operationArgument>
 *
 * operationArgument can be:
 *  1) title keyword                  -> title search (case-insensitive, contains)
 *  2) 13-digit ISBN                  -> ISBN search (exact match)
 *  3) title:author:isbn:copies       -> add new book (then keep file sorted by title)
 */
public class LibraryBookTracker {


    private static int validRecordsProcessed = 0;
    private static int searchResults = 0;   
    private static int booksAdded = 0;      
    private static int errorsEncountered = 0; 


    private static final int W_TITLE = 30;
    private static final int W_AUTHOR = 20;
    private static final int W_ISBN = 15;
    private static final int W_COPIES = 5;

    public static void main(String[] args) {

        Path catalogPath = null;

        try {
            
            if (args.length < 2) {
                throw new InsufficientArgumentsException("Fewer than two command-line arguments (args.length < 2).");
            }

            
            String catalogFile = args[0];
            if (!catalogFile.endsWith(".txt")) {
                throw new InvalidFileNameException("First argument does not end with .txt");
            }

            catalogPath = Paths.get(catalogFile);

            
            createCatalogIfMissing(catalogPath);

           
            List<Book> books = readCatalog(catalogPath);

            
            String op = args[1];

            
            if (op.length() == 13 && !op.matches("\\d{13}")) {
                throw new InvalidISBNException("Operation argument looks like ISBN but is not 13 digits (contains non-numeric).");
            }

            
            if (op.matches("\\d{13}")) {
                doIsbnSearch(books, op);

            
            } else if (op.contains(":")) {
               
                Book newBook = parseBookRecord(op); 
                doAddBook(books, newBook, catalogPath);

           
            } else {
                doTitleSearch(books, op);
            }

        } catch (BookCatalogException e) {
          
            errorsEncountered++;
            safeLogOperationError(catalogPath, args, e);
            System.out.println("Error: " + e.getClass().getSimpleName() + ": " + e.getMessage());

        } catch (IOException e) {
          
            errorsEncountered++;
            safeLogRaw(catalogPath, "IO ERROR", e.getMessage());
            System.out.println("Error: IOException: " + e.getMessage());

        } catch (Exception e) {
          
            errorsEncountered++;
            safeLogRaw(catalogPath, "UNEXPECTED ERROR", e.getMessage());
            System.out.println("Unexpected error: " + e.getMessage());

        } finally {
           
            printStatistics();

            
            System.out.println("Thank you for using the Library Book Tracker.");
        }
    }

    
    private static void createCatalogIfMissing(Path catalogPath) throws IOException {
        Path parent = catalogPath.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        if (!Files.exists(catalogPath)) {
            Files.createFile(catalogPath);
        }
    }

   
    
   
    private static List<Book> readCatalog(Path catalogPath) throws IOException {
        List<Book> books = new ArrayList<>();

        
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
        }

        return books;
    }

    
    
   
    private static Book parseBookRecord(String record) throws BookCatalogException {
        String[] parts = record.split(":", -1); 
        if (parts.length != 4) {
            throw new MalformedBookEntryException("Book entry must have exactly 4 fields: Title:Author:ISBN:Copies");
        }

        String title = parts[0].trim();
        String author = parts[1].trim();
        String isbn = parts[2].trim();
        String copiesStr = parts[3].trim();

        
        if (title.isEmpty()) {
            throw new MalformedBookEntryException("Title is empty.");
        }
        if (author.isEmpty()) {
            throw new MalformedBookEntryException("Author is empty.");
        }
        if (!isbn.matches("\\d{13}")) {
            throw new InvalidISBNException("ISBN is not exactly 13 digits or contains non-numeric characters.");
        }

        int copies;
        try {
            copies = Integer.parseInt(copiesStr);
        } catch (NumberFormatException e) {
            throw new MalformedBookEntryException("Copies is not an integer.");
        }
        if (copies <= 0) {
            throw new MalformedBookEntryException("Copies is not a positive integer.");
        }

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
            if (b.isbn.equals(isbn)) {
                matches.add(b);
            }
        }

        if (matches.size() > 1) {
            throw new DuplicateISBNException("More than one book with the same ISBN found in an ISBN search.");
        }

        printHeader();
        if (matches.size() == 1) {
            printBook(matches.get(0));
            searchResults = 1;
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

        booksAdded = 1;
        searchResults = 0; 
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

    private static void safeLogOperationError(Path catalogPath, String[] args, Exception ex) {
        String offendingOp = (args != null && args.length >= 2) ? args[1] : "N/A";
        String msg = ex.getClass().getSimpleName() + ": " + ex.getMessage();

        
        safeLog(catalogPath, "INVALID OPERATION", offendingOp, msg);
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
        } catch (Exception ignored) {
           
        }
    }

    private static Path getLogPath(Path catalogPath) {
        if (catalogPath == null) {
            return Paths.get("errors.log");
        }
        Path parent = catalogPath.getParent();
        if (parent == null) {
            return Paths.get("errors.log");
        }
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
    public BookCatalogException(String message) {
        super(message);
    }
}

class InvalidISBNException extends BookCatalogException {
    public InvalidISBNException(String message) {
        super(message);
    }
}

class DuplicateISBNException extends BookCatalogException {
    public DuplicateISBNException(String message) {
        super(message);
    }
}

class MalformedBookEntryException extends BookCatalogException {
    public MalformedBookEntryException(String message) {
        super(message);
    }
}

class InsufficientArgumentsException extends BookCatalogException {
    public InsufficientArgumentsException(String message) {
        super(message);
    }
}

class InvalidFileNameException extends BookCatalogException {
    public InvalidFileNameException(String message) {
        super(message);
    }
}