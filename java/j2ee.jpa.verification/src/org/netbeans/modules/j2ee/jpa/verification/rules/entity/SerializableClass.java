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
package org.netbeans.modules.j2ee.jpa.verification.rules.entity;

import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.io.IOException;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.modules.j2ee.jpa.model.JPAAnnotations;
import org.netbeans.modules.j2ee.jpa.model.JPAHelper;
import org.netbeans.modules.j2ee.jpa.model.ModelUtils;
import org.netbeans.modules.j2ee.jpa.verification.JPAProblemContext;
import org.netbeans.modules.j2ee.jpa.verification.common.Utilities;
import org.netbeans.modules.j2ee.jpa.verification.fixes.ImplementSerializable;
import org.netbeans.modules.j2ee.metadata.model.api.MetadataModel;
import org.netbeans.modules.j2ee.metadata.model.api.MetadataModelAction;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Entity;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.EntityMappingsMetadata;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.IdClass;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.MappedSuperclass;
import org.netbeans.modules.j2ee.persistence.dd.common.Persistence;
import org.netbeans.spi.editor.hints.ErrorDescription;
import org.netbeans.spi.editor.hints.Fix;
import org.netbeans.spi.java.hints.ErrorDescriptionFactory;
import org.netbeans.spi.java.hints.Hint;
import org.netbeans.spi.java.hints.HintContext;
import org.netbeans.spi.java.hints.TriggerPattern;
import org.netbeans.spi.java.hints.TriggerPatterns;
import org.openide.util.NbBundle;

/**
 * @author Sanjeeb.Sahoo@Sun.COM
 * @author Tomasz.Slota@Sun.COM
 */
@Hint(id = "o.n.m.j2ee.jpa.verification.SerializableClass",
        displayName = "#SerializableClass.display.name",
        description = "#SerializableClass.desc",
        category = "javaee/jpa",
        enabled = true,
        suppressWarnings = "SerializableClass")
@NbBundle.Messages({
    "SerializableClass.display.name=Entity implements Serializable verification",
    "SerializableClass.desc=If an entity instance is to be passed by value as a detached object (e.g., through a remote interface), the entity class must implement the Serializable interface."
})
public class SerializableClass {

    @TriggerPatterns(value = {
        @TriggerPattern(value = JPAAnnotations.JAKARTA_ENTITY),
        @TriggerPattern(value = JPAAnnotations.JAKARTA_EMBEDDABLE),
        @TriggerPattern(value = JPAAnnotations.JAKARTA_ID_CLASS),
        @TriggerPattern(value = JPAAnnotations.JAVAX_ENTITY),
        @TriggerPattern(value = JPAAnnotations.JAVAX_EMBEDDABLE),
        @TriggerPattern(value = JPAAnnotations.JAVAX_ID_CLASS)
    })
    public static ErrorDescription apply(HintContext hc) {
        if (hc.isCanceled() || !JPAHelper.isAnnotationTrigger(hc.getPath())) {//NOI18N
            return null;//we pass only if it is an annotation
        }

        final JPAProblemContext ctx = ModelUtils.getOrCreateCachedContext(hc);
        if (ctx == null || hc.isCanceled()) {
            return null;
        }
        if (JPAHelper.isAtLeast(ctx.getJpaVersion(), Persistence.VERSION_3_2)) {
            // since Jakarta Persistence 3.2 neither entities nor primary key classes
            // are required to implement Serializable
            return null;
        }

        TypeElement subject = ctx.getJavaClass();

        // works for @IdClass as well as fully qualified @javax/jakarta.persistence.IdClass
        Element annType = hc.getInfo().getTrees().getElement(hc.getPath());
        boolean idClass = annType instanceof TypeElement
                && (((TypeElement) annType).getQualifiedName().contentEquals(JPAAnnotations.JAKARTA_ID_CLASS)
                    || ((TypeElement) annType).getQualifiedName().contentEquals(JPAAnnotations.JAVAX_ID_CLASS));
        if (idClass) {
            final IdClass[] idclass = {null};
            try {
                MetadataModel<EntityMappingsMetadata> model = ModelUtils.getModel(hc.getInfo().getFileObject());
                model.runReadAction(new MetadataModelAction<EntityMappingsMetadata, Void>() {
                    @Override
                    public Void run(EntityMappingsMetadata metadata) {
                        if (ctx.getModelElement() instanceof Entity entity) {
                            idclass[0] = entity.getIdClass();

                        } else if (ctx.getModelElement() instanceof MappedSuperclass mappedSuperclass) {
                            idclass[0] = mappedSuperclass.getIdClass();
                        }
                        return null;
                    }
                });
            } catch (IOException ex) {
            }



            if (idclass[0] == null || idclass[0].getClass2() == null) {
                return null;
            }

            subject = hc.getInfo().getElements().getTypeElement(idclass[0].getClass2());
        }

        // Does the entity directly implement java.io.Serializable
        if (subject == null || extendsFromSerializable(subject)) {
            return null;
        }

        // Check if the super class implements java.io.Serializable
        // See issue 139751
        TypeMirror superCls = subject.getSuperclass();
        while (superCls instanceof DeclaredType) {
            TypeElement superElem = (TypeElement) ((DeclaredType) superCls).asElement();
            if (extendsFromSerializable(superElem)) {
                return null;
            }
            superCls = superElem.getSuperclass();
        }


        Fix fix = new ImplementSerializable(ctx.getFileObject(), ElementHandle.create(subject));


        if (idClass) {
            return ErrorDescriptionFactory.forTree(
                    hc,
                    hc.getPath().getParentPath(),
                    NbBundle.getMessage(SerializableClass.class, "MSG_NonSerializableClass"),
                    fix);
        } else {
            TreePath par = hc.getPath();
            while (par != null && par.getParentPath() != null && par.getLeaf().getKind() != Tree.Kind.CLASS) {
                par = par.getParentPath();
            }

            Utilities.TextSpan underlineSpan = Utilities.getUnderlineSpan(
                    ctx.getCompilationInfo(), par.getLeaf());
            return ErrorDescriptionFactory.forSpan(
                    hc,
                    underlineSpan.getStartOffset(),
                    underlineSpan.getEndOffset(),
                    NbBundle.getMessage(SerializableClass.class, "MSG_NonSerializableClass"),
                    fix);
        }

    }

    private static boolean extendsFromSerializable(TypeElement subject) {
        for (TypeMirror iface : subject.getInterfaces()) {
            if ("java.io.Serializable".equals(iface.toString())) { //NOI18N
                return true;
            } else if (iface instanceof DeclaredType iType) {
                if (extendsFromSerializable((TypeElement) iType.asElement())) {
                    return true;
                }
            }
        }
        return false;
    }
}
