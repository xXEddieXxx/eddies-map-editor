package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AboutTest {

  @Test
  @DisplayName("people.txt: a person per line as part and name, comments and blanks left out")
  void readsPeople() {
    // given
    final String text = "# who is named\n\nAuthor: Eddie Endisch\n Contributor : Jane: Doe \n";

    // when
    final List<About.Person> people = About.people(text);

    // then
    assertThat(people)
        .as("the name may hold a colon, only the first one splits")
        .containsExactly(
            new About.Person("Author", "Eddie Endisch"), new About.Person("Contributor", "Jane: Doe"));
  }

  @Test
  @DisplayName("About names the author from people.txt and links the licence")
  void showsAuthorAndLicence() {
    // given the packed people.txt

    // when
    final List<String> texts = texts(About.content(null));

    // then
    assertThat(String.join("\n", texts))
        .as("the author comes from the packed people.txt")
        .contains("Eddie Endisch")
        .contains("GNU General Public License")
        .contains("GPL 3 licence ›");
  }

  @Test
  @DisplayName("About names Lucide, whose icons the drawing tools show, with its licence and link")
  void namesTheIconSet() {
    // when
    final List<String> texts = texts(About.content(null));

    // then
    assertThat(String.join("\n", texts))
        .as("the icon set, its licence and the link to it")
        .contains("Lucide, ISC licence")
        .contains("Lucide ›");
  }

  @Test
  @DisplayName("About names the sources of a base map's borders, each with its licence and link")
  void namesTheBaseMapsSources() {
    // when
    final List<String> texts = texts(About.content(null));

    // then
    assertThat(String.join("\n", texts))
        .as("Natural Earth, and historical-basemaps for the world in a year")
        .contains("Natural Earth, public domain")
        .contains("Natural Earth ›")
        .contains("historical-basemaps, GPL 3")
        .contains("historical-basemaps ›");
  }

  private static List<String> texts(final Container container) {
    final List<String> texts = new ArrayList<>();
    for (final var child : container.getComponents()) {
      if (child instanceof JLabel label) {
        texts.add(label.getText());
      } else if (child instanceof AbstractButton button) {
        texts.add(button.getText());
      } else if (child instanceof Container inner) {
        texts.addAll(texts(inner));
      }
    }
    return texts;
  }
}
