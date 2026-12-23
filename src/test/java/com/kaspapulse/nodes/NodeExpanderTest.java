package com.kaspapulse.nodes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class NodeExpanderTest {
    private static final Place FALKENSTEIN = new Place("Falkenstein", "DE", 50.5, 12.4, 18);
    private static final Place LONDON = new Place("London", "GB", 51.5, -0.1, 4);

    @Test
    void expandsEachPlaceIntoItsNodeCountWithUniqueIds() {
        List<Node> nodes = NodeExpander.expand(List.of(FALKENSTEIN, LONDON));

        assertThat(nodes).hasSize(22);
        assertThat(nodes.stream().map(Node::id).distinct()).hasSize(22);
        assertThat(nodes.stream().filter(n -> n.cc().equals("DE"))).hasSize(18);
    }

    @Test
    void keepsEveryNodeNearItsCityAndPutsTheFirstAtTheCityItself() {
        List<Node> nodes = NodeExpander.expand(List.of(FALKENSTEIN));

        assertThat(nodes.getFirst().lat()).isEqualTo(50.5);
        assertThat(nodes.getFirst().lng()).isEqualTo(12.4);
        assertThat(nodes).allSatisfy(n -> {
            assertThat(Math.abs(n.lat() - 50.5)).isLessThanOrEqualTo(0.3);
            assertThat(Math.abs(n.lng() - 12.4)).isLessThanOrEqualTo(0.5);
        });
    }

    @Test
    void isDeterministic() {
        assertThat(NodeExpander.expand(List.of(FALKENSTEIN, LONDON)))
                .isEqualTo(NodeExpander.expand(List.of(FALKENSTEIN, LONDON)));
    }

    @Test
    void aPlaceWithZeroReportedNodesStillGetsOneDot() {
        Place empty = new Place("Nowhere", "XX", 1.0, 2.0, 0);

        assertThat(NodeExpander.expand(List.of(empty))).hasSize(1);
    }
}
