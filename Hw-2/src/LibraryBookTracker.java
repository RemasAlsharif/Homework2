 import exceptions.*;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

public class LibraryBookTracker {

    private static final int TITLE_W = 30;
    private static final int AUTHOR_W = 20;
    private static final int ISBN_W = 15;
    private static final int COPIES_W = 5;

    private static int validCount = 0;
    private static int searchCount = 0;
    private static int addedCount = 0;
    private static int errorCount = 0;

    public static void main(String[] args) {
        Path catalogPath = null;
        Path errorLogPath = null;

        try {
            validateArgs(args);

            catalogPath = prepareCatalog(args[0]);                 
            errorLogPath = resolveErrorLog(catalogPath);           

            List<Book> books = loadValidBooks(catalogPath, errorLogPath);

            String op = args[1].trim();
            runOperation(op, books, catalogPath, errorLogPath);

        } catch (BookCatalogException e) {
            errorCount++;
            if (errorLogPath != null) {
                logError(errorLogPath, "EXCEPTION", safeOp(args), e);
            }
            System.out.println("Error: " + e.getMessage());

        } catch (IOException e) {
            errorCount++;
            System.out.println("I/O Error: " + e.getMessage());

        } finally {
            printStats();
            System.out.println("Thank you for using the Library Book Tracker.");
        }
    }

    // Step 1: arguments 
    private static void validateArgs(String[] args) throws BookCatalogException {
        if (args.length < 2) throw new InsufficientArgumentsException("Need 2 arguments: <catalog.txt> <operation>");
        if (!args[0].endsWith(".txt")) throw new InvalidFileNameException("Catalog file must end with .txt");
    }

    private static String safeOp(String[] args) {
        return (args != null && args.length >= 2) ? args[1] : "N/A";
    }

    //  Step 2: prepare files 
    private static Path prepareCatalog(String pathStr) throws IOException {
        Path catalog = Paths.get(pathStr);
        Path parent = catalog.getParent();

        if (parent != null && !Files.exists(parent)) Files.createDirectories(parent);
        if (!Files.exists(catalog)) Files.createFile(catalog);

        return catalog;
    }

    private static Path resolveErrorLog(Path catalogPath) throws IOException {
        Path parent = catalogPath.getParent();
        Path log = (parent == null) ? Paths.get("errors.log") : parent.resolve("errors.log");
        if (!Files.exists(log)) Files.createFile(log);
        return log;
    }

    // Step 3: load validate catalog 
    private static List<Book> loadValidBooks(Path catalog, Path log) throws IOException {
        List<Book> books = new ArrayList<>();
        for (String line : Files.readAllLines(catalog)) {
            if (line == null) continue;
            String raw = line.trim();
            if (raw.isEmpty()) continue;

            try {
                Book b = parseBookText(raw, "Catalog line must be: Title:Author:ISBN:Copies");
                books.add(b);
                validCount++;
            } catch (BookCatalogException e) {
                errorCount++;
                logError(log, "INVALID LINE", raw, e);
            }
        }
        return books;
    }

    // Step 4: operation 
    private static void runOperation(String op, List<Book> books, Path catalog, Path log)
            throws IOException, BookCatalogException {

        if (isDigits(op) && !isIsbn13(op)) {
            errorCount++;
            InvalidISBNException ex = new InvalidISBNException("ISBN must be exactly 13 digits.");
            logError(log, "INVALID OP", op, ex);
            System.out.println("Error: " + ex.getMessage());
            return;
        }

        if (isIsbn13(op)) {
            handleIsbnSearch(op, books);
            return;
        }

        if (looksLikeRecord(op)) {
            handleAddRecord(op, books, catalog, log);
            return;
        }

        handleTitleSearch(op, books);
    }

    private static void handleIsbnSearch(String isbn, List<Book> books) throws BookCatalogException {
        List<Book> matches = new ArrayList<>();
        for (Book b : books) if (b.getIsbn().equals(isbn)) matches.add(b);

        if (matches.size() > 1) throw new DuplicateISBNException("Duplicate ISBN found in catalog: " + isbn);

        if (matches.size() == 1) {
            printHeader();
            printBook(matches.get(0));
            searchCount = 1;
        } else {
            // no results → allowed, but still show header if you want
            printHeader();
            searchCount = 0;
        }
    }

    private static void handleTitleSearch(String keyword, List<Book> books) {
        String k = keyword.toLowerCase(Locale.ROOT);
        printHeader();
        for (Book b : books) {
            if (b.getTitle().toLowerCase(Locale.ROOT).contains(k)) {
                printBook(b);
                searchCount++;
            }
        }
    }

    private static void handleAddRecord(String record, List<Book> books, Path catalog, Path log) throws IOException {
        try {
            Book newBook = parseBookText(record, "New record must be: title:author:isbn:copies");
            books.add(newBook);
            addedCount = 1;

            books.sort(Comparator.comparing(Book::getTitle, String.CASE_INSENSITIVE_ORDER));

            List<String> out = new ArrayList<>();
            for (Book b : books) out.add(b.toCatalogLine());
            Files.write(catalog, out, StandardOpenOption.TRUNCATE_EXISTING);

            printHeader();
            printBook(newBook);

        } catch (BookCatalogException e) {
            errorCount++;
            logError(log, "INVALID OP", record, e);
            System.out.println("Error: " + e.getMessage());
        }
    }

    // Validation 
    private static Book parseBookText(String text, String badFormatMsg) throws BookCatalogException {
        String[] parts = text.split(":", -1);
        if (parts.length != 4) throw new MalformedBookEntryException(badFormatMsg);

        String title = parts[0].trim();
        String author = parts[1].trim();
        String isbn = parts[2].trim();
        String copiesStr = parts[3].trim();

        if (title.isEmpty()) throw new MalformedBookEntryException("Title is empty.");
        if (author.isEmpty()) throw new MalformedBookEntryException("Author is empty.");

        if (!isIsbn13(isbn)) throw new InvalidISBNException("ISBN must be 13 digits.");

        int copies;
        try {
            copies = Integer.parseInt(copiesStr);
        } catch (NumberFormatException e) {
            throw new MalformedBookEntryException("Copies must be an integer.");
        }
        if (copies <= 0) throw new MalformedBookEntryException("Copies must be > 0.");

        return new Book(title, author, isbn, copies);
    }

    // Logging 
    private static void logError(Path log, String type, String offendingText, Exception e) {
        String ts = LocalDateTime.now().toString();
        String line = "[" + ts + "] " + type + ": \"" + offendingText + "\" - "
                + e.getClass().getSimpleName() + ": " + e.getMessage();

        try (BufferedWriter bw = Files.newBufferedWriter(log, StandardOpenOption.APPEND)) {
            bw.write(line);
            bw.newLine();
        } catch (IOException ignored) {}
    }

    // Output
    private static void printHeader() {
        System.out.printf("%-" + TITLE_W + "s %-" + AUTHOR_W + "s %-" + ISBN_W + "s %" + COPIES_W + "s%n",
                "Title", "Author", "ISBN", "Copies");
        System.out.println("-".repeat(TITLE_W + 1 + AUTHOR_W + 1 + ISBN_W + 1 + COPIES_W));
    }

    private static void printBook(Book b) {
        System.out.printf("%-" + TITLE_W + "s %-" + AUTHOR_W + "s %-" + ISBN_W + "s %" + COPIES_W + "d%n",
                cut(b.getTitle(), TITLE_W),
                cut(b.getAuthor(), AUTHOR_W),
                b.getIsbn(),
                b.getCopies());
    }

    private static void printStats() {
        System.out.println();
        System.out.println("Valid records processed: " + validCount);
        System.out.println("Search results: " + searchCount);
        System.out.println("Books added: " + addedCount);
        System.out.println("Errors encountered: " + errorCount);
    }


    private static boolean isDigits(String s) { return s != null && s.matches("\\d+"); }
    private static boolean isIsbn13(String s) { return s != null && s.matches("\\d{13}"); }
    private static boolean looksLikeRecord(String s) { return s != null && s.split(":", -1).length == 4; }

    private static String cut(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max - 1) + "…";
    }
}