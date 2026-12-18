package model;

public class Event {
    private final int id;
    private final String name;
    private final String date;
    private final int totalSeats;
    private int availableSeats;

    public Event(int id, String name, String date, int totalSeats) {
        this.id = id;
        this.name = name;
        this.date = date;
        this.totalSeats = totalSeats;
        this.availableSeats = totalSeats;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDate() {
        return date;
    }

    public int getTotalSeats() {
        return totalSeats;
    }

    public int getAvailableSeats() {
        return availableSeats;
    }

    public boolean hasAvailableSeats() {
        return availableSeats > 0;
    }

    /** Уменьшает количество доступных мест на один билет. */
    public void decrementSeats() {
        decrementSeats(1);
    }

    /** Уменьшает количество доступных мест на число купленных билетов. */
    public void decrementSeats(int count) {
        if (count > 0) {
            availableSeats = Math.max(0, availableSeats - count);
        }
    }

    /** Увеличивает количество доступных мест на один билет. */
    public void incrementSeats() {
        incrementSeats(1);
    }

    /**
     * Увеличивает количество доступных мест на число отменённых билетов.
     * Не превышает totalSeats.
     */
    public void incrementSeats(int count) {
        if (count > 0) {
            availableSeats = Math.min(totalSeats, availableSeats + count);
        }
    }

    @Override
    public String toString() {
        return "Event{id=" + id + ", name='" + name + "', date='" + date
                + "', available=" + availableSeats + "/" + totalSeats + "}";
    }
}
