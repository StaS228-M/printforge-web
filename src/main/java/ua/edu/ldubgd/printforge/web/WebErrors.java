package ua.edu.ldubgd.printforge.web;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import ua.edu.ldubgd.printforge.workshop.WorkshopException;

@ControllerAdvice(basePackageClasses = WorkshopController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class WebErrors {
    @ExceptionHandler(WorkshopException.class)
    String workshop(WorkshopException error, Model model, HttpServletResponse response) {
        return render(error.getStatus(), error.getMessage(), model, response);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    String invalid(Model model, HttpServletResponse response) {
        return render(HttpStatus.BAD_REQUEST, "Уточніть параметри запиту.", model, response);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    String conflict(Model model, HttpServletResponse response) {
        return render(HttpStatus.CONFLICT, "Дані змінилися. Оновіть сторінку та повторіть дію.", model, response);
    }

    private static String render(HttpStatus status, String detail, Model model, HttpServletResponse response) {
        response.setStatus(status.value());
        model.addAttribute("detail", detail);
        return switch (status) {
            case NOT_FOUND -> "error/404";
            case FORBIDDEN -> "error/403";
            default -> "error/request";
        };
    }
}
