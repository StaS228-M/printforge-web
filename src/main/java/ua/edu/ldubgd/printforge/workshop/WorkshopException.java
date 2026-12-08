package ua.edu.ldubgd.printforge.workshop;

import org.springframework.http.HttpStatus;

public class WorkshopException extends RuntimeException {
    private final HttpStatus status;

    private WorkshopException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() { return status; }

    public static WorkshopException notFound(String message) {
        return new WorkshopException(HttpStatus.NOT_FOUND, message);
    }

    public static WorkshopException conflict(String message) {
        return new WorkshopException(HttpStatus.CONFLICT, message);
    }

    public static WorkshopException forbidden(String message) {
        return new WorkshopException(HttpStatus.FORBIDDEN, message);
    }

    public static WorkshopException badRequest(String message) {
        return new WorkshopException(HttpStatus.BAD_REQUEST, message);
    }
}
