package com.inventory;

/** Error with a message that is safe to show the user. */
class AppException extends RuntimeException {
    AppException(String message) {
        super(message);
    }

    AppException(Throwable cause) {
        super(friendly(cause), cause);
    }

    private static String friendly(Throwable t) {
        String m = String.valueOf(t.getMessage());
        if (m.contains("UNIQUE constraint failed")) {
            if (m.contains("sku")) return "A product with this SKU already exists";
            if (m.contains("email")) return "A user with this email already exists";
            if (m.contains("po_number")) return "A purchase order with this number already exists";
            return "A record with this name already exists";
        }
        if (m.contains("FOREIGN KEY constraint failed")) return "This record is referenced by other records";
        if (m.contains("CHECK constraint failed")) return "A value is out of the allowed range";
        if (m.contains("append-only")) return "History records are append-only and cannot be changed";
        return m;
    }
}
