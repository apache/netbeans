/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.acp.ui.chat;

import com.agentclientprotocol.sdk.spec.AcpSchema.BooleanPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.CreateElicitationRequest;
import com.agentclientprotocol.sdk.spec.AcpSchema.CreateElicitationResponse;
import com.agentclientprotocol.sdk.spec.AcpSchema.ElicitationPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.ElicitationSchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.IntegerPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.NumberPropertySchema;
import com.agentclientprotocol.sdk.spec.AcpSchema.StringPropertySchema;
import java.awt.Component;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import org.netbeans.modules.acp.ui.AcpDialogs;
import org.netbeans.modules.acp.ui.HtmlUtils;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.util.NbBundle;

@NbBundle.Messages({
    "TTL_Elicitation=Agent Input Request",
    "BTN_Accept=Accept",
    "BTN_Decline=Decline"
})
final class AcpElicitationDialog {

    private AcpElicitationDialog() {
    }

    static CreateElicitationResponse show(CreateElicitationRequest request) {
        return show(request, () -> false);
    }

    /**
     * Asks the user for the agent's form, declined when they decline or close
     * it, or once {@code ended} says the agent went away.
     */
    static CreateElicitationResponse show(CreateElicitationRequest request, BooleanSupplier ended) {
        return AcpDialogs.ask(showing -> showForm(request, showing), ended, CreateElicitationResponse.decline());
    }

    private static CreateElicitationResponse showForm(CreateElicitationRequest request,
            Consumer<JComponent> showing) {
        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        if (request.message() != null && !request.message().isEmpty()) {
            form.add(new JLabel("<html><p style='width:350px'>"
                    + HtmlUtils.escapeHtml(request.message()) + "</p></html>"));
            form.add(Box.createVerticalStrut(8));
        }

        Map<String, Supplier<Object>> fields = new LinkedHashMap<>();
        ElicitationSchema schema = request.requestedSchema();
        if (schema != null && schema.properties() != null) {
            schema.properties().forEach((name, property) -> {
                fields.put(name, addField(form, name, property));
                form.add(Box.createVerticalStrut(4));
            });
        }

        String title = schema != null && schema.title() != null ? schema.title() : Bundle.TTL_Elicitation();
        String accept = Bundle.BTN_Accept();
        JScrollPane scroll = new JScrollPane(form);
        DialogDescriptor dialog = new DialogDescriptor(scroll, title,
                true, new Object[]{accept, Bundle.BTN_Decline()}, accept,
                DialogDescriptor.DEFAULT_ALIGN, null, null);
        showing.accept(scroll);
        if (!accept.equals(DialogDisplayer.getDefault().notify(dialog))) {
            return CreateElicitationResponse.decline();
        }
        Map<String, Object> content = new LinkedHashMap<>();
        fields.forEach((name, value) -> content.put(name, value.get()));
        return CreateElicitationResponse.accept(content);
    }

    private static Supplier<Object> addField(JPanel form, String name, ElicitationPropertySchema property) {
        if (property instanceof BooleanPropertySchema bool) {
            JCheckBox field = HtmlUtils.plain(new JCheckBox(bool.title() != null ? bool.title() : name,
                    Boolean.TRUE.equals(bool.defaultValue())));
            form.add(field);
            return field::isSelected;
        }
        if (property instanceof StringPropertySchema string) {
            addLabel(form, string.title() != null ? string.title() : name);
            List<Choice> choices = choices(string);
            if (!choices.isEmpty()) {
                JComboBox<Choice> field = new JComboBox<>(choices.toArray(Choice[]::new));
                field.setRenderer(new PlainRenderer());
                choices.stream().filter(choice -> choice.value().equals(string.defaultValue())).findFirst()
                        .ifPresent(field::setSelectedItem);
                form.add(field);
                return () -> field.getSelectedItem() instanceof Choice choice ? choice.value() : null;
            }
            JTextField field = new JTextField(string.defaultValue(), 25);
            form.add(field);
            return field::getText;
        }
        if (property instanceof IntegerPropertySchema integer) {
            addLabel(form, integer.title() != null ? integer.title() : name);
            long min = integer.minimum() != null ? integer.minimum() : Long.MIN_VALUE;
            long max = integer.maximum() != null ? integer.maximum() : Long.MAX_VALUE;
            long value = Math.max(min, Math.min(max, integer.defaultValue() != null ? integer.defaultValue() : 0));
            JSpinner field = new JSpinner(new SpinnerNumberModel(Long.valueOf(value), Long.valueOf(min),
                    Long.valueOf(max), Long.valueOf(1)));
            form.add(field);
            // The model does not keep a value set from code within its bounds.
            return () -> Math.max(min, Math.min(max, ((Number) field.getValue()).longValue()));
        }
        if (property instanceof NumberPropertySchema number) {
            addLabel(form, number.title() != null ? number.title() : name);
            double min = number.minimum() != null ? number.minimum() : -Double.MAX_VALUE;
            double max = number.maximum() != null ? number.maximum() : Double.MAX_VALUE;
            double value = Math.max(min, Math.min(max, number.defaultValue() != null ? number.defaultValue() : 0));
            JSpinner field = new JSpinner(new SpinnerNumberModel(value, min, max, 1.0));
            form.add(field);
            return () -> Math.max(min, Math.min(max, ((Number) field.getValue()).doubleValue()));
        }
        addLabel(form, name);
        JTextField field = new JTextField(25);
        form.add(field);
        return field::getText;
    }

    /** A value the agent offers, with the title it gives it. */
    record Choice(String value, String title) {
        @Override
        public String toString() {
            return title != null && !title.isBlank() ? title : value;
        }
    }

    private static List<Choice> choices(StringPropertySchema string) {
        if (string.enumValues() != null && !string.enumValues().isEmpty()) {
            return string.enumValues().stream().filter(Objects::nonNull).map(value -> new Choice(value, null)).toList();
        }
        if (string.oneOf() != null) {
            return string.oneOf().stream().filter(option -> option.constValue() != null)
                    .map(option -> new Choice(option.constValue(), option.title())).toList();
        }
        return List.of();
    }

    /** Shows the agent's values as text, never as HTML. */
    private static final class PlainRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;

        PlainRenderer() {
            putClientProperty("html.disable", Boolean.TRUE); // NOI18N
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                boolean isSelected, boolean cellHasFocus) {
            return super.getListCellRendererComponent(list, String.valueOf(value), index, isSelected, cellHasFocus);
        }
    }

    private static void addLabel(JPanel form, String text) {
        form.add(HtmlUtils.plain(new JLabel(text + ":")));
    }
}
