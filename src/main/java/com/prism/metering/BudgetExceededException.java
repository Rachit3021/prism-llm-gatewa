
package com.prism.metering;

// Custom exception thrown when a spending limit is exceeded.
public class BudgetExceededException extends RuntimeException {

    // Constructor accepts a descriptive error message.
    public BudgetExceededException(String message) {
        super(message);
    }
}
