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
package org.netbeans.modules.languages.cup;

import org.netbeans.api.lexer.Language;
import org.netbeans.core.spi.multiview.MultiViewElement;
import org.netbeans.core.spi.multiview.text.MultiViewEditorElement;
import org.netbeans.modules.csl.api.OccurrencesFinder;
import org.netbeans.modules.csl.api.SemanticAnalyzer;
import org.netbeans.modules.csl.api.StructureScanner;
import org.netbeans.modules.csl.spi.DefaultLanguageConfig;
import org.netbeans.modules.csl.spi.LanguageRegistration;
import org.netbeans.modules.languages.cup.lexer.CupLexer;
import org.netbeans.modules.languages.cup.lexer.CupTokenId;
import org.netbeans.modules.languages.cup.lexer.CupTokenId.CupLanguageHierarchy;
import org.netbeans.modules.languages.cup.parsing.CupParser;
import org.netbeans.modules.languages.cup.parsing.CupParserResult;
import org.netbeans.modules.parsing.spi.Parser;
import org.netbeans.spi.lexer.Lexer;
import org.netbeans.spi.lexer.LexerRestartInfo;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionReferences;
import org.openide.filesystems.MIMEResolver;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.windows.TopComponent;

import static org.netbeans.modules.languages.cup.CupLanguage.MIME_TYPE;

@MIMEResolver.ExtensionRegistration(
        extension = {"cup"},
        displayName = "Java CUP",
        mimeType = MIME_TYPE,
        position = 197
)

@ActionReferences({
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "System", id = "org.openide.actions.OpenAction"),
            position = 100,
            separatorAfter = 200
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "Edit", id = "org.openide.actions.CutAction"),
            position = 300
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "Edit", id = "org.openide.actions.CopyAction"),
            position = 400
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "Edit", id = "org.openide.actions.PasteAction"),
            position = 500,
            separatorAfter = 600
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "Edit", id = "org.openide.actions.DeleteAction"),
            position = 700
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "System", id = "org.openide.actions.RenameAction"),
            position = 800,
            separatorAfter = 900
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "System", id = "org.openide.actions.SaveAsTemplateAction"),
            position = 1000,
            separatorAfter = 1100
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "System", id = "org.openide.actions.FileSystemAction"),
            position = 1200,
            separatorAfter = 1300
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "System", id = "org.openide.actions.ToolsAction"),
            position = 1400
    ),
    @ActionReference(
            path = "Loaders/text/x-cup/Actions",
            id = @ActionID(category = "System", id = "org.openide.actions.PropertiesAction"),
            position = 1500
    ),
    @ActionReference(
            path = "Editors/text/x-cup/Popup",
            id = @ActionID(category = "Refactoring", id = "org.netbeans.modules.refactoring.api.ui.WhereUsedAction"),
            position = 1600
    ),})

@LanguageRegistration(mimeType = "text/x-cup", useMultiview = true)
public class CupLanguage extends DefaultLanguageConfig {

    public static final String MIME_TYPE = "text/x-cup"; //NOI18N

    public static Language<CupTokenId> getLexerLanguageInstance() {
        return language;
    }

    @NbBundle.Messages("Source=&Source")
    @MultiViewElement.Registration(displayName = "#Source",
            iconBase = "org/netbeans/modules/languages/cup/resources/cup.png",
            persistenceType = TopComponent.PERSISTENCE_ONLY_OPENED,
            preferredID = "jcup.source",
            mimeType = MIME_TYPE,
            position = 2)
    public static MultiViewEditorElement createMultiViewEditorElement(Lookup context) {
        return new MultiViewEditorElement(context);
    }

    public CupLanguage() {
        super();
    }

    @Override
    public Language<CupTokenId> getLexerLanguage() {
        return language;
    }

    @Override
    public String getDisplayName() {
        return "Java CUP"; //NOI18N
    }

    @Override
    public String getPreferredExtension() {
        return "cup"; // NOI18N
    }

    @Override
    public String getLineCommentPrefix() {
        return "//"; // NOI18N
    }

    @Override
    public Parser getParser() {
        return new CupParser();
    }

    @Override
    public SemanticAnalyzer<CupParserResult> getSemanticAnalyzer() {
        return new CupSemanticAnalyzer();
    }

    @Override
    public boolean hasOccurrencesFinder() {
        return true;
    }

    @Override
    public OccurrencesFinder<CupParserResult> getOccurrencesFinder() {
        return new CupOccurrencesFinder(MarkOccurencesSettings.getCurrentNode());
    }

    @Override
    @SuppressWarnings("deprecation") // Implementation is mandatory if getStructureScanner is present
    public boolean hasStructureScanner() {
        return true;
    }

    @Override
    public StructureScanner getStructureScanner() {
        return new CupStructureScanner();
    }

    private static final Language<CupTokenId> language
            = new CupLanguageHierarchy() {

                @Override
                protected String mimeType() {
                    return CupLanguage.MIME_TYPE;
                }

                @Override
                protected Lexer<CupTokenId> createLexer(LexerRestartInfo<CupTokenId> info) {
                    return new CupLexer(info);
                }

            }.language();
}
