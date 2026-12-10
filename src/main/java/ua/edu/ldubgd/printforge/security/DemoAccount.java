package ua.edu.ldubgd.printforge.security;

enum DemoAccount {
    OPERATOR("Admin1", "operator@printforge.test", "PRINTFORGE_DEMO_OPERATOR_PASSWORD"),
    CUSTOMER("Client1", "client@printforge.test", "PRINTFORGE_DEMO_CLIENT_PASSWORD"),
    SECOND_CUSTOMER("Client2", "client2@printforge.test", "PRINTFORGE_DEMO_CLIENT2_PASSWORD");

    final String login;
    final String email;
    final String passwordVariable;

    DemoAccount(String login, String email, String passwordVariable) {
        this.login = login;
        this.email = email;
        this.passwordVariable = passwordVariable;
    }

    static String emailForLogin(String identifier) {
        String login = identifier.strip();
        for (DemoAccount account : values()) {
            if (account.login.equalsIgnoreCase(login)) {
                return account.email;
            }
        }
        return login;
    }
}
