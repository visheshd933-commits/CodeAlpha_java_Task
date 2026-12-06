import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Hotel Reservation System - console based.
 * Rooms: Standard / Deluxe / Suite.
 * Bookings "bookings.txt" file mein save hoti hain, isliye program
 * dobara chalane par bhi purani bookings mil jaati hain.
 */
public class HotelReservation {

    // ---------- room categories ----------
    enum Category {
        STANDARD(2000), DELUXE(3500), SUITE(6000);

        final double pricePerNight;

        Category(double price) {
            this.pricePerNight = price;
        }
    }

    static class Room {
        final int number;
        final Category category;

        Room(int number, Category category) {
            this.number = number;
            this.category = category;
        }
    }

    // ---------- booking ----------
    static class Booking {
        int id;
        String guest;
        int roomNo;
        LocalDate checkIn;
        int nights;
        double amount;
        String paidBy;   // payment method

        LocalDate checkOut() {
            return checkIn.plusDays(nights);
        }

        boolean clashesWith(LocalDate start, int stayNights) {
            LocalDate end = start.plusDays(stayNights);
            return start.isBefore(checkOut()) && checkIn.isBefore(end);
        }

        String toLine() {
            return id + "|" + guest + "|" + roomNo + "|" + checkIn + "|"
                    + nights + "|" + amount + "|" + paidBy;
        }

        static Booking fromLine(String line) {
            String[] p = line.split("\\|");
            Booking b = new Booking();
            b.id = Integer.parseInt(p[0]);
            b.guest = p[1];
            b.roomNo = Integer.parseInt(p[2]);
            b.checkIn = LocalDate.parse(p[3]);
            b.nights = Integer.parseInt(p[4]);
            b.amount = Double.parseDouble(p[5]);
            b.paidBy = p[6];
            return b;
        }
    }

    // ---------- state ----------
    private static final Path DATA_FILE = Paths.get("bookings.txt");
    private static final List<Room> rooms = new ArrayList<>();
    private static final List<Booking> bookings = new ArrayList<>();
    private static final Scanner sc = new Scanner(System.in);

    public static void main(String[] args) {
        setupRooms();
        loadBookings();

        boolean running = true;
        while (running) {
            System.out.println("\n===== HOTEL RESERVATION SYSTEM =====");
            System.out.println("1. Search available rooms");
            System.out.println("2. Book a room");
            System.out.println("3. Cancel a booking");
            System.out.println("4. View booking details");
            System.out.println("5. View all bookings");
            System.out.println("0. Exit");

            switch (askInt("Choose: ")) {
                case 1 -> searchRooms();
                case 2 -> bookRoom();
                case 3 -> cancelBooking();
                case 4 -> viewBooking();
                case 5 -> listBookings();
                case 0 -> running = false;
                default -> System.out.println("Invalid choice.");
            }
        }
        System.out.println("Thank you, visit again!");
    }

    // ---------- setup & file handling ----------
    private static void setupRooms() {
        for (int n = 101; n <= 104; n++) rooms.add(new Room(n, Category.STANDARD));
        for (int n = 201; n <= 203; n++) rooms.add(new Room(n, Category.DELUXE));
        for (int n = 301; n <= 302; n++) rooms.add(new Room(n, Category.SUITE));
    }

    private static void loadBookings() {
        if (!Files.exists(DATA_FILE)) return;
        try {
            for (String line : Files.readAllLines(DATA_FILE)) {
                if (!line.isBlank()) bookings.add(Booking.fromLine(line));
            }
        } catch (IOException | RuntimeException e) {
            System.out.println("Could not read old bookings: " + e.getMessage());
        }
    }

    private static void saveBookings() {
        List<String> lines = new ArrayList<>();
        for (Booking b : bookings) lines.add(b.toLine());
        try {
            Files.write(DATA_FILE, lines);
        } catch (IOException e) {
            System.out.println("Warning: could not save bookings (" + e.getMessage() + ")");
        }
    }

    // ---------- features ----------
    private static void searchRooms() {
        LocalDate in = askDate("Check-in date (yyyy-mm-dd): ");
        int nights = askPositive("Number of nights: ");
        System.out.println("\nAvailable rooms from " + in + " to " + in.plusDays(nights));

        boolean any = false;
        for (Room r : rooms) {
            if (isFree(r.number, in, nights)) {
                System.out.printf("Room %d  %-9s Rs %.0f / night%n",
                        r.number, r.category, r.category.pricePerNight);
                any = true;
            }
        }
        if (!any) System.out.println("Sorry, everything is booked for those dates.");
    }

    private static void bookRoom() {
        System.out.print("Guest name: ");
        String guest = sc.nextLine().trim().replace("|", "");
        if (guest.isEmpty()) {
            System.out.println("Name is required.");
            return;
        }

        System.out.println("Categories: 1) Standard  2) Deluxe  3) Suite");
        int c = askInt("Pick category: ");
        if (c < 1 || c > 3) {
            System.out.println("Invalid category.");
            return;
        }
        Category cat = Category.values()[c - 1];

        LocalDate in = askDate("Check-in date (yyyy-mm-dd): ");
        int nights = askPositive("Number of nights: ");

        System.out.println("Free " + cat + " rooms:");
        List<Integer> freeRooms = new ArrayList<>();
        for (Room r : rooms) {
            if (r.category == cat && isFree(r.number, in, nights)) {
                freeRooms.add(r.number);
                System.out.println("  Room " + r.number);
            }
        }
        if (freeRooms.isEmpty()) {
            System.out.println("No " + cat + " room is free for those dates.");
            return;
        }

        int chosen = askInt("Enter room number: ");
        if (!freeRooms.contains(chosen)) {
            System.out.println("That room is not in the free list.");
            return;
        }

        double total = cat.pricePerNight * nights;
        System.out.printf("Total bill: Rs %.2f%n", total);

        String method = simulatePayment(total);
        if (method == null) {
            System.out.println("Payment not completed, booking dropped.");
            return;
        }

        Booking b = new Booking();
        b.id = nextBookingId();
        b.guest = guest;
        b.roomNo = chosen;
        b.checkIn = in;
        b.nights = nights;
        b.amount = total;
        b.paidBy = method;
        bookings.add(b);
        saveBookings();

        System.out.println("\nBooking confirmed!");
        printBooking(b);
    }

    private static void cancelBooking() {
        Booking b = findBooking(askInt("Booking id to cancel: "));
        if (b == null) {
            System.out.println("No such booking.");
            return;
        }
        printBooking(b);
        System.out.print("Really cancel? (y/n): ");
        if (sc.nextLine().trim().equalsIgnoreCase("y")) {
            bookings.remove(b);
            saveBookings();
            System.out.printf("Cancelled. Rs %.2f will be refunded to your %s (simulated).%n",
                    b.amount, b.paidBy);
        } else {
            System.out.println("Cancellation aborted.");
        }
    }

    private static void viewBooking() {
        Booking b = findBooking(askInt("Booking id: "));
        if (b == null) System.out.println("No such booking.");
        else printBooking(b);
    }

    private static void listBookings() {
        if (bookings.isEmpty()) {
            System.out.println("No bookings yet.");
            return;
        }
        for (Booking b : bookings) {
            System.out.printf("#%d  %-15s Room %d  %s -> %s  Rs %.0f%n",
                    b.id, b.guest, b.roomNo, b.checkIn, b.checkOut(), b.amount);
        }
    }

    // ---------- payment simulation ----------
    private static String simulatePayment(double amount) {
        System.out.println("Payment: 1) Card  2) UPI  3) Cash at desk  0) Cancel");
        int opt = askInt("Pick method: ");
        String method;
        switch (opt) {
            case 1 -> method = "Card";
            case 2 -> method = "UPI";
            case 3 -> method = "Cash";
            default -> { return null; }
        }
        System.out.printf("Press Enter to pay Rs %.2f via %s...", amount, method);
        sc.nextLine();
        System.out.println("Processing... payment successful.");
        return method;
    }

    // ---------- helpers ----------
    private static boolean isFree(int roomNo, LocalDate in, int nights) {
        for (Booking b : bookings) {
            if (b.roomNo == roomNo && b.clashesWith(in, nights)) return false;
        }
        return true;
    }

    private static Booking findBooking(int id) {
        for (Booking b : bookings) {
            if (b.id == id) return b;
        }
        return null;
    }

    private static int nextBookingId() {
        int max = 1000;
        for (Booking b : bookings) max = Math.max(max, b.id);
        return max + 1;
    }

    private static void printBooking(Booking b) {
        System.out.println("-------------------------------");
        System.out.println("Booking ID : " + b.id);
        System.out.println("Guest      : " + b.guest);
        System.out.println("Room       : " + b.roomNo);
        System.out.println("Check-in   : " + b.checkIn);
        System.out.println("Check-out  : " + b.checkOut());
        System.out.println("Nights     : " + b.nights);
        System.out.printf("Amount     : Rs %.2f (paid by %s)%n", b.amount, b.paidBy);
        System.out.println("-------------------------------");
    }

    private static int askInt(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                return Integer.parseInt(sc.nextLine().trim());
            } catch (NumberFormatException e) {
                System.out.println("Enter a whole number please.");
            }
        }
    }

    private static int askPositive(String prompt) {
        while (true) {
            int v = askInt(prompt);
            if (v > 0) return v;
            System.out.println("Value must be at least 1.");
        }
    }

    private static LocalDate askDate(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                LocalDate d = LocalDate.parse(sc.nextLine().trim());
                if (d.isBefore(LocalDate.now())) {
                    System.out.println("Date cannot be in the past.");
                    continue;
                }
                return d;
            } catch (DateTimeParseException e) {
                System.out.println("Use the format yyyy-mm-dd, e.g. 2026-12-25");
            }
        }
    }
}
