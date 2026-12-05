package tw.cinema.domain;

public record Ticket(String seat, Type type, int basePrice, int discount) {
    public int price() {
        return basePrice - discount;
    }

    public enum Type {
        ADULT("全票", 300),
        STUDENT("學生票", 250);

        private final String label;
        private final int basePrice;

        Type(String label, int basePrice) {
            this.label = label;
            this.basePrice = basePrice;
        }

        public int basePrice() {
            return basePrice;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record Selection(String seat, Type type) {
    }
}
