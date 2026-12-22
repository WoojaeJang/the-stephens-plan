package io.github.woojaejang.stephensplan;

import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class StephensPlanApplication {
  public static void main(String[] args) {
    String desktop = System.getProperty("stephens.desktop");
    if (desktop != null && System.getenv().getOrDefault("STEPHENS_OPERATOR_KEY", "").isBlank()) {
      if (GraphicsEnvironment.isHeadless())
        throw new IllegalStateException("STEPHENS_OPERATOR_KEY를 설정해 주세요.");
      String title = "event".equals(desktop) ? "본행사" : "실전 테스트";
      var input = new JPasswordField(22);
      var message = new Object[] {"이번 실행에서 사용할 사회자 운영 키를 입력하세요.", input};
      while (true) {
        if (JOptionPane.showConfirmDialog(null, message, "스테파노스 플랜 · " + title,
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        char[] password = input.getPassword();
        String key = new String(password);
        Arrays.fill(password, '\0');
        input.setText("");
        if (key.isBlank()) continue;
        System.setProperty("app.operator-key", key);
        break;
      }
    }
    SpringApplication.run(StephensPlanApplication.class, args);
  }
}
