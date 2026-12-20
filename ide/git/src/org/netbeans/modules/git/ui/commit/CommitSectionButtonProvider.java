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
package org.netbeans.modules.git.ui.commit;

import java.awt.EventQueue;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JButton;
import javax.swing.text.BadLocationException;
import org.netbeans.api.diff.Difference;
import org.netbeans.editor.BaseDocument;
import org.netbeans.libs.git.GitRepositoryState;
import org.netbeans.modules.git.FileInformation;
import org.netbeans.modules.git.FileInformation.Status;
import org.netbeans.modules.git.Git;
import org.netbeans.modules.git.GitFileNode.GitLocalFileNode;
import org.netbeans.modules.git.GitModuleConfig;
import org.netbeans.modules.git.ui.repository.RepositoryInfo;
import org.netbeans.modules.git.utils.GitUtils;
import org.netbeans.modules.versioning.spi.VCSContext;
import org.netbeans.modules.versioning.ui.diff.action.DiffSectionButtonProvider;
import org.netbeans.modules.versioning.ui.diff.action.DiffSectionContext;
import org.netbeans.modules.versioning.util.Utils;
import org.netbeans.modules.versioning.util.common.VCSCommitFilter;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.SaveCookie;
import org.openide.filesystems.FileObject;
import org.openide.util.HelpCtx;
import org.openide.util.ImageUtilities;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;
import org.openide.util.lookup.ServiceProvider;

/**
 * Offers a "commit this section" button in the diff-section tooltip.
 *
 * <p>The button commits only the clicked section of the file with the
 * regular git commit dialog: the editor document is temporarily swapped to
 * the base content plus the selected section, saved, committed, and then
 * restored (without saving) once the background commit has finished, so the
 * remaining changes stay in the editor for the next commit.
 */
@ServiceProvider(service = DiffSectionButtonProvider.class)
@NbBundle.Messages({
    "# {0} - context display name", "# {1} - current branch",
    "CTL_CommitSection.title={0} - {1}",
    "TT_CommitSection=Commit this change",
    "LBL_CommitSection_Progress=Committing section",
    "MSG_CommitSection.conflict=The file is in conflict, resolve the conflict before committing.",
    "MSG_CommitSection.state=Committing a single section is not supported while the repository is in a merge, cherry-pick or similar state.",
    "MSG_CommitSection.readOnly=The file is read-only, the section cannot be committed.",
    "CTL_CommitSection.staged=Staged changes",
        """
        MSG_CommitSection.staged=The file has staged changes in the git index.
        Committing this section will commit the working tree content of the file
        and replace the staged version.

        Do you want to continue?
        """,
    "MSG_CommitSection.saveError=Saving the file failed, the commit was cancelled.",
    "MSG_CommitSection.error=Committing the section failed."
})
public final class CommitSectionButtonProvider implements DiffSectionButtonProvider {

    private static final Logger LOG = Logger.getLogger(CommitSectionButtonProvider.class.getName()); // NOI18N
    private static final String ICON_RESOURCE = "org/netbeans/modules/git/resources/icons/commit.png"; // NOI18N

    @Override
    public JButton createButton(DiffSectionContext context) {
        if (context.getBaseText() == null || context.getDocument() == null || context.getFile() == null) {
            return null;
        }
        File file = context.getFile();
        if (Git.getInstance().getRepositoryRoot(file) == null) {
            return null;
        }
        // show button, unless marked as conflict
        FileInformation info = Git.getInstance().getFileStatusCache().getStatus(file);
        if (info.containsStatus(Status.IN_CONFLICT)) {
            return null;
        }
        JButton button = new JButton(ImageUtilities.loadImageIcon(ICON_RESOURCE, false));
        button.setToolTipText(NbBundle.getMessage(CommitSectionButtonProvider.class, "TT_CommitSection")); // NOI18N
        button.addActionListener(e -> commitSection(context));
        return button;
    }

    private void commitSection(DiffSectionContext context) {
        File file = context.getFile();
        File repository = Git.getInstance().getRepositoryRoot(file);
        if (repository == null) {
            return;
        }
        FileInformation info = Git.getInstance().getFileStatusCache().getStatus(file);
        if (info.containsStatus(Status.IN_CONFLICT)) {
            notifyError(NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.conflict")); // NOI18N
            return;
        }
        GitRepositoryState state = RepositoryInfo.getInstance(repository).getRepositoryState();
        if (state != GitRepositoryState.SAFE) {
            notifyError(NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.state")); // NOI18N
            return;
        }
        BaseDocument document = context.getDocument();
        if (!document.isModifiable()) {
            notifyError(NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.readOnly")); // NOI18N
            return;
        }
        if (info.containsStatus(Status.MODIFIED_HEAD_INDEX)) {
            NotifyDescriptor descriptor = new NotifyDescriptor(
                    NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.staged"), // NOI18N
                    NbBundle.getMessage(CommitSectionButtonProvider.class, "CTL_CommitSection.staged"), // NOI18N
                    NotifyDescriptor.OK_CANCEL_OPTION, NotifyDescriptor.QUESTION_MESSAGE, null, null);
            if (DialogDisplayer.getDefault().notify(descriptor) != NotifyDescriptor.OK_OPTION) {
                return;
            }
        }

        final String backup;
        try {
            backup = document.getText(0, document.getLength());
        } catch (BadLocationException ex) {
            LOG.log(Level.WARNING, "failed to read the document content", ex);
            return;
        }
        String sectionText = splice(context.getBaseText(), context.getDifference());
        if (!swapDocument(document, sectionText)) {
            return;
        }
        // persist the swapped content, the commit reads from disk
        FileObject fileObject = context.getFileObject();
        SaveCookie saveCookie = fileObject != null ? fileObject.getLookup().lookup(SaveCookie.class) : null;
        if (saveCookie == null) {
            restoreDocument(document, backup);
            notifyError(NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.saveError")); // NOI18N
            return;
        }
        try {
            saveCookie.save();
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "failed to save the swapped document", ex);
            restoreDocument(document, backup);
            notifyError(NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.saveError")); // NOI18N
            return;
        }

        VCSContext vcsContext = GitUtils.getContextForFiles(new File[] { file });
        GitCommitPanel panel = GitCommitPanel.create(new File[] { file }, repository,
                CommitAction.identifyUser(repository), true, FileInformation.Mode.HEAD_VS_WORKING_TREE);
        String title = NbBundle.getMessage(CommitSectionButtonProvider.class, "CTL_CommitSection.title", // NOI18N
                Utils.getContextDisplayName(vcsContext), RepositoryInfo.getInstance(repository).getActiveBranch().getName());
        boolean ok = panel.open(vcsContext, new HelpCtx(CommitSectionButtonProvider.class), title);
        if (ok) {
            GitModuleConfig.getDefault().setLastCanceledCommitMessage(""); // NOI18N
            panel.getParameters().storeCommitMessage();
            List<GitLocalFileNode> commitFiles = panel.getCommitTable().getCommitFiles();
            VCSCommitFilter selectedFilter = panel.getSelectedFilter();
            RequestProcessor rp = Git.getInstance().getRequestProcessor(repository);
            CommitAction.CommitProgressSupport support =
                    new CommitAction.CommitProgressSupport(panel, commitFiles, selectedFilter, state);
            support.start(rp, repository, NbBundle.getMessage(CommitSectionButtonProvider.class, "LBL_CommitSection_Progress")); // NOI18N
            // restore the remaining changes once the commit task has finished;
            // the per-repository request processor is single-threaded, so the
            // restore is guaranteed to run after the commit
            rp.execute(() -> EventQueue.invokeLater(() -> restoreDocument(document, backup)));
        } else {
            if (!panel.getParameters().getCommitMessage().isEmpty()) {
                GitModuleConfig.getDefault().setLastCanceledCommitMessage(panel.getParameters().getCommitMessage());
            }
            restoreDocument(document, backup);
        }
    }

    private static void notifyError(String message) {
        DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(message));
    }

    /**
     * Replaces the document content with the given text in a single atomic
     * update.
     *
     * @return true on success, false on failure (the document is left
     *         unchanged, the atomic update is rolled back automatically)
     */
    private static boolean swapDocument(BaseDocument document, String text) {
        try {
            document.runAtomic(() -> replaceContent(document, text));
            return true;
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "failed to swap document content", ex);
            notifyError(NbBundle.getMessage(CommitSectionButtonProvider.class, "MSG_CommitSection.error")); // NOI18N
            return false;
        }
    }

    private static void restoreDocument(BaseDocument document, String backup) {
        try {
            document.runAtomic(() -> replaceContent(document, backup));
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "failed to restore document content", ex);
        }
    }

    private static void replaceContent(BaseDocument document, String text) {
        try {
            document.remove(0, document.getLength());
            document.insertString(0, text, null);
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * Splices the given section into the base text, i.e. applies only this
     * single difference to the base content.
     */
    static String splice(String baseText, Difference diff) {
        return switch (diff.getType()) {
            case Difference.ADD: {
                int ins = lineStart(baseText, diff.getFirstStart() + 1);
                yield baseText.substring(0, ins) + diff.getSecondText() + baseText.substring(ins);
            }
            case Difference.CHANGE: {
                int start = lineStart(baseText, diff.getFirstStart());
                int end = lineStart(baseText, diff.getFirstEnd() + 1);
                yield baseText.substring(0, start) + diff.getSecondText() + baseText.substring(end);
            }
            case Difference.DELETE:
            default: {
                int start = lineStart(baseText, diff.getFirstStart());
                int end = lineStart(baseText, diff.getFirstEnd() + 1);
                yield baseText.substring(0, start) + baseText.substring(end);
            }
        };
    }

    /**
     * Returns the character offset where the given 1-based line starts, or
     * the text length when the line number is beyond the end of the text.
     */
    private static int lineStart(String text, int line) {
        int pos = 0;
        for (int l = 1; l < line; l++) {
            int nl = text.indexOf('\n', pos);
            if (nl == -1) {
                return text.length();
            }
            pos = nl + 1;
        }
        return pos;
    }

}
