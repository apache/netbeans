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
package org.netbeans.modules.j2ee.jpa.verification.rules.attribute;

import com.sun.source.tree.Tree;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.modules.j2ee.jpa.model.AttributeWrapper;
import org.netbeans.modules.j2ee.jpa.model.JPAAnnotations;
import org.netbeans.modules.j2ee.jpa.model.JPAHelper;
import org.netbeans.modules.j2ee.jpa.model.ModelUtils;
import org.netbeans.modules.j2ee.jpa.verification.JPAEntityAttributeCheck;
import org.netbeans.modules.j2ee.jpa.verification.JPAProblemContext;
import org.netbeans.modules.j2ee.jpa.verification.common.Utilities;
import org.netbeans.modules.j2ee.jpa.verification.fixes.CreateManyToOneRelationshipHint;
import org.netbeans.modules.j2ee.jpa.verification.fixes.CreateOneToOneRelationshipHint;
import org.netbeans.modules.j2ee.jpa.verification.fixes.CreateUnidirManyToOneRelationship;
import org.netbeans.modules.j2ee.jpa.verification.fixes.CreateUnidirOneToOneRelationship;
import org.netbeans.modules.j2ee.metadata.model.api.MetadataModel;
import org.netbeans.modules.j2ee.metadata.model.api.MetadataModelAction;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.Entity;
import org.netbeans.modules.j2ee.persistence.api.metadata.orm.EntityMappingsMetadata;
import org.netbeans.spi.editor.hints.ErrorDescription;
import org.netbeans.spi.editor.hints.Fix;
import org.netbeans.spi.java.hints.ErrorDescriptionFactory;
import org.netbeans.spi.java.hints.HintContext;
import org.openide.util.NbBundle;

/**
 *
 * @author Tomasz.Slota@Sun.COM
 */
public class RelationshipForEntityTypeAttrDefined extends JPAEntityAttributeCheck {

    private static final Set<String> SINGLE_VALUED_MAPPINGS = Set.of(
            JPAAnnotations.JAKARTA_ONE_TO_ONE, JPAAnnotations.JAKARTA_MANY_TO_ONE,
            JPAAnnotations.JAKARTA_EMBEDDED, JPAAnnotations.JAKARTA_TRANSIENT,
            JPAAnnotations.JAVAX_ONE_TO_ONE, JPAAnnotations.JAVAX_MANY_TO_ONE,
            JPAAnnotations.JAVAX_EMBEDDED, JPAAnnotations.JAVAX_TRANSIENT);

    @Override
    public Collection<ErrorDescription> check(final JPAProblemContext ctx, final HintContext hc, final AttributeWrapper attrib) {

        // Not applicable for embeddable classes, which do not have relationships.
        if (ctx.isEmbeddable()) {
            return null;
        }

        // the metadata model may be stale (e.g. right after a fix added a relationship),
        // check the editor content too
        if (JPAHelper.getFirstAnnotationFromGivenSet(attrib.getJavaElement(), SINGLE_VALUED_MAPPINGS) != null) {
            return null;
        }


        final Element typeElement = ctx.getCompilationInfo().getTypes().asElement(attrib.getType());
        final ArrayList<ErrorDescription> ret = new ArrayList<>();

        if (typeElement != null && typeElement.getKind() == ElementKind.CLASS) {
            try {
                MetadataModel<EntityMappingsMetadata> model = ModelUtils.getModel(hc.getInfo().getFileObject());
                model.runReadAction(new MetadataModelAction<EntityMappingsMetadata, Void>() {
                    @Override
                    public Void run(EntityMappingsMetadata metadata) {


                        Entity entity = ModelUtils.getEntity(ctx.getMetaData(), ((TypeElement) typeElement));

                        if (entity != null) {
                            boolean isJakarta = JPAHelper.isJakarta(ctx.getJavaClass(), ctx.getCompilationInfo().getElements());
                            //not appliable to derived ids, it's already attribute and relationship
                            //if id and have one-one and many-one
                            List<? extends AnnotationMirror> anns = attrib.getJavaElement().getAnnotationMirrors();
                            if (anns != null) {
                                boolean id = false;
                                boolean rel = false;
                                String idAnn = isJakarta ? JPAAnnotations.JAKARTA_ID : JPAAnnotations.JAVAX_ID;
                                String manyToOneAnn = isJakarta ? JPAAnnotations.JAKARTA_MANY_TO_ONE : JPAAnnotations.JAVAX_MANY_TO_ONE;
                                String oneToOneAnn = isJakarta ? JPAAnnotations.JAKARTA_ONE_TO_ONE : JPAAnnotations.JAVAX_ONE_TO_ONE;
                                for (AnnotationMirror ann : anns) {
                                    String annName = ann.getAnnotationType().asElement().toString();
                                    if (annName.equals(idAnn)) {
                                        id = true;
                                    } else if (annName.equals(manyToOneAnn) || annName.equals(oneToOneAnn)) {
                                        rel = true;
                                    }
                                    if (id && rel) {
                                        return null;//in future more strict verification may be done
                                    }
                                }

                            }
                            //other cases
                            ElementHandle<TypeElement> classHandle = ElementHandle.create(ctx.getJavaClass());
                            ElementHandle<Element> elemHandle = ElementHandle.create(attrib.getJavaElement());
                            String remoteClassName = ((TypeElement) typeElement).getQualifiedName().toString();

                            Fix fix1 = new CreateUnidirOneToOneRelationship(ctx.getFileObject(),
                                    classHandle, elemHandle, isJakarta);

                            Fix fix2 = new CreateOneToOneRelationshipHint(ctx.getFileObject(),
                                    classHandle,
                                    ctx.getAccessType(),
                                    attrib.getName(),
                                    remoteClassName,
                                    isJakarta);

                            Fix fix3 = new CreateUnidirManyToOneRelationship(ctx.getFileObject(),
                                    classHandle,
                                    elemHandle,
                                    isJakarta);

                            Fix fix4 = new CreateManyToOneRelationshipHint(ctx.getFileObject(),
                                    classHandle,
                                    ctx.getAccessType(),
                                    attrib.getName(),
                                    remoteClassName,
                                    isJakarta);
                            Tree elementTree = ctx.getCompilationInfo().getTrees().getTree(attrib.getJavaElement());

                            Utilities.TextSpan underlineSpan = Utilities.getUnderlineSpan(
                                    ctx.getCompilationInfo(), elementTree);

                            ErrorDescription error = ErrorDescriptionFactory.forSpan(
                                    hc,
                                    underlineSpan.getStartOffset(),
                                    underlineSpan.getEndOffset(),
                                    NbBundle.getMessage(RelationshipForEntityTypeAttrDefined.class, "MSG_EntityRelationNotDefined"),
                                    fix1, fix2, fix3, fix4);
                            ret.add(error);


                        }
                        return null;
                    }
                });
            } catch (IOException ex) {
            }
        }

        return ret;
    }
}
